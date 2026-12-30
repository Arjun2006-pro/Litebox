package dev.litebox

import android.app.*
import android.content.*
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Build
import android.system.Os
import android.system.OsConstants
import androidx.core.app.NotificationCompat
import java.io.Closeable
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class SessionConfig(val desktop: String = "icewm", val hd: Boolean = false) {
    val resolution get() = if (hd) "1920x1080" else "1280x720"
}
data class State(val ready: Boolean = false, val bytes: Long = -1, val phase: String = "",
    val progress: Float? = null, val active: Boolean = false, val error: String? = null)

interface LinuxRuntime {
    fun start(fs: RootFs, settings: SessionConfig): Process
}

class ProotRuntime(private val app: Context) : LinuxRuntime {
    override fun start(fs: RootFs, settings: SessionConfig): Process {
        val native = app.applicationInfo.nativeLibraryDir
        val tmp = File(app.cacheDir,"proot").also { it.mkdirs() }
        val shm = File(fs.root,"tmp/shm").also { it.mkdirs() }
        val loader = "$native/libloader.so"
        check(File(loader).canExecute()) { "This installation is missing its ARM runtime." }
        val args = listOf("$native/libsession.so","$native/libproot.so","--kill-on-exit",
            "--sysvipc","--link2symlink","-0","-r",fs.root.path,
            "-b","/dev","-b","/proc","-b","/sys","-b",shm.path+":/dev/shm",
            "-w","/root","/bin/sh","/usr/local/bin/litebox",settings.resolution,settings.desktop,
            kotlin.random.Random.nextInt(100,999).toString())
        return ProcessBuilder(args).directory(fs.root).redirectErrorStream(true).apply {
            environment().clear()
            environment().putAll(mapOf("PROOT_LOADER" to loader,"PROOT_TMP_DIR" to tmp.path,
                "LD_LIBRARY_PATH" to native, "PROOT_NO_SECCOMP" to "1",
                "HOME" to "/root", "TMPDIR" to "/tmp", "PATH" to "/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin"))
        }.start()
    }
}

interface DisplayBridge : Closeable {
    fun connect(fs: RootFs, target: FrameSink)
    fun read()
    fun pointer(x: Int,y: Int,mask: Int)
    fun key(code: Int,down: Boolean)
    fun refresh()
}

class VncBridge : DisplayBridge {
    private val socket = LocalSocket()
    @Volatile private var wire: Rfb? = null
    override fun connect(fs: RootFs, target: FrameSink) {
        socket.connect(LocalSocketAddress(fs.socket.path,LocalSocketAddress.Namespace.FILESYSTEM))
        socket.soTimeout = 15000
        val client = Rfb(socket.inputStream,socket.outputStream,target)
        client.handshake()
        socket.soTimeout = 0
        wire=client
    }
    override fun read() { checkNotNull(wire).message() }
    override fun pointer(x: Int,y: Int,mask: Int) { wire?.pointer(x,y,mask) }
    override fun key(code: Int,down: Boolean) { wire?.key(code,down) }
    override fun refresh() { wire?.request(false) }
    override fun close() {
        wire=null
        runCatching { socket.shutdownInput() }
        runCatching { socket.shutdownOutput() }
        runCatching { socket.close() }
    }
}

class StopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        current?.stop()
    }
    companion object { @Volatile var current: SandboxManager?=null }
}

class SandboxManager(
    private val app: Context,
    private val runtime: LinuxRuntime = ProotRuntime(app),
    private val newBridge: () -> DisplayBridge = { VncBridge() }
) {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val fs = RootFs(app)
    private val notices = app.getSystemService(NotificationManager::class.java)!!
    val state = MutableStateFlow(State(ready=fs.installed))
    val screen = ScreenBuffer()
    @Volatile private var pending: Job? = null
    @Volatile private var session: Job? = null
    @Volatile private var bridge: DisplayBridge? = null
    @Volatile private var process: Process? = null
    private val inputs = Dispatchers.IO.limitedParallelism(1)
    val supported = Build.SUPPORTED_ABIS.contains(BuildConfig.ABI)

    init { scope.launch { measure() } }

    private fun measure() {
        val size=fs.storage()
        state.update { it.copy(bytes=size, ready=fs.installed) }
    }
    fun needsDownload(de: String) = when(de) {
        "xfce" -> !File(fs.root,"usr/bin/startxfce4").exists()
        "lxqt" -> !File(fs.root,"usr/bin/startlxqt").exists()
        else -> false
    }
    private fun change(phase: String, progress: Float? = null) {
        state.update { it.copy(phase=phase, progress=progress, error=null) }
    }
    fun dismissError() { state.update { it.copy(error=null) } }

    fun install(reset: Boolean=false, start: SessionConfig?=null) {
        if (!supported || pending?.isActive==true || session!=null) return
        change(if (reset) "Removing Alpine" else "Preparing Alpine")
        pending=scope.launch {
            try {
                if (reset) fs.erase()
                fs.install { change("Installing Alpine",it) }
                measure()
                ensureActive()
                if (start!=null) {
                    val task=scope.launch(start=CoroutineStart.LAZY) { runDesktop(start) }
                    session=task
                    task.invokeOnCompletion {
                        session=null
                        state.update { it.copy(active=false,phase="",progress=null) }
                        scope.launch { measure() }
                    }
                    task.start()
                } else change("")
            } catch (e: Exception) {
                state.update { it.copy(phase="",progress=null,ready=fs.installed,
                    error=if (e is CancellationException) null else e.message ?: "Installation failed") }
            }
        }
    }

    private suspend fun runDesktop(settings: SessionConfig) = supervisorScope {
        val group=AtomicInteger(0)
        val connected=CompletableDeferred<Unit>()
        val display = newBridge()
        var tail=""
        var reader: Job?=null
        try {
            change(if (needsDownload(settings.desktop)) "Installing optional desktop packages" else "Starting Linux desktop")
            fs.setDns()
            ensureActive()
            val child=runtime.start(fs,settings)
            process=child
            bridge=display
            StopReceiver.current=this@SandboxManager
            notifyRunning()
            val owner=coroutineContext.job
            reader=launch {
                try {
                    child.inputStream.bufferedReader().useLines { lines ->
                        lines.forEachIndexed { i,line ->
                            if (i==0 && line.startsWith("LITEBOX_GROUP=")) {
                                group.set(line.substringAfter('=').toInt())
                            } else if (line=="LITEBOX_READY") connected.complete(Unit)
                            else tail=(tail+"\n"+line.take(320)).takeLast(720)
                        }
                    }
                } catch (_: Exception) { }
                if (!connected.isCompleted) connected.completeExceptionally(
                    IllegalStateException("Linux exited before the display was ready. "+tail))
                else if (owner.isActive) display.close()
            }
            withTimeout(if(needsDownload(settings.desktop)) 600000L else 120000L) { connected.await() }
            ensureActive()
            display.connect(fs,screen)
            ensureActive()
            state.update { it.copy(active=true,phase="",progress=null) }
            while (isActive) display.read()
        } catch (e: Exception) {
            if (isActive) state.update { it.copy(error=e.message ?: "Desktop stopped. "+tail) }
        } finally {
            withContext(NonCancellable) {
                display.close()
                bridge=null
                StopReceiver.current=null
                notices.cancel(24)
                val child=process
                process=null
                if (child!=null) {
                    runCatching { child.outputStream.use { it.write("stop\n".toByteArray()) } }
                    delay(350)
                    val pid=group.get()
                    if (pid>1) runCatching { Os.kill(-pid,OsConstants.SIGTERM) }
                    child.destroy()
                    delay(150)
                    if (pid>1) runCatching { Os.kill(-pid,OsConstants.SIGKILL) }
                    runCatching { child.inputStream.close() }
                }
                reader?.cancel()
                screen.release()
            }
        }
    }

    fun stop() {
        val job=session
        if (job!=null) {
            state.update { it.copy(active=false,phase="Stopping desktop") }
            job.cancel()
            val b=bridge
            scope.launch { b?.close() }
        } else if(pending?.isActive==true) pending?.cancel()
    }

    fun close() { stop(); scope.cancel() }

    fun launchApp(name: String) {
        require(name in listOf("files","edit","term","web"))
        val child=process ?: return
        scope.launch(inputs) {
            runCatching { child.outputStream.run { write((name+"\n").toByteArray()); flush() } }
        }
    }
    fun input(block: DisplayBridge.()->Unit) {
        val b=bridge ?: return
        scope.launch(inputs) { runCatching { if (bridge===b) b.block() } }
    }

    private fun notifyRunning() {
        if (Build.VERSION.SDK_INT>=26)
            notices.createNotificationChannel(NotificationChannel("session","Desktop session",NotificationManager.IMPORTANCE_LOW))
        val action=PendingIntent.getBroadcast(app,0,Intent(app,StopReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=NotificationCompat.Builder(app,"session")
            .setSmallIcon(R.drawable.ic_running).setContentTitle("Sandbox is running")
            .setContentText("LiteBox • Alpine Linux").setOngoing(true).setSilent(true)
            .addAction(R.drawable.ic_running,"Stop",action).build()
        runCatching { notices.notify(24,notification) }
    }
}
