package dev.litebox

import android.content.Context
import android.net.ConnectivityManager
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FilterInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

internal fun entryName(name: String): String {
    require(name.length > 2 && name[0] in "dxlf" && name[1] == '/')
    return name.substring(2).also {
        require(it.split('/').none { part -> part.isEmpty() || part == "." || part == ".." })
    }
}

// Never follow Linux symlinks when measuring or deleting a guest, including after user edits.
private fun visit(file: File, remove: Boolean): Long {
    val stat = try { Os.lstat(file.path) } catch (_: android.system.ErrnoException) { return 0 }
    var bytes = stat.st_blocks * 512L
    if (OsConstants.S_ISDIR(stat.st_mode)) {
        file.listFiles()?.forEach { bytes += visit(it, remove) }
    }
    if (remove) check(file.delete()) { "Could not remove " + file.name }
    return bytes
}

class RootFs(private val context: Context) {
    private val base = File(context.filesDir, "alpine")
    val root = File(base, "rootfs")
    val installed get() = File(root, ".litebox-ready").isFile
    val socket get() = File(root, "tmp/litebox.rfb")
    fun storage(): Long = visit(base, false)

    fun erase() { visit(base, true) }

    suspend fun install(progress: (Float) -> Unit) {
        if (installed) return
        val staging = File(base,"extracting")
        visit(staging, true)
        check(staging.mkdirs())
        val length = context.assets.openFd("rootfs.zip").use { it.length }
        val links = mutableListOf<Pair<File, String>>()
        try {
            val source = object : FilterInputStream(context.assets.open("rootfs.zip")) {
                var position = 0L
                override fun read(bytes: ByteArray, off: Int, len: Int): Int {
                    val n = super.read(bytes, off, len)
                    if (n > 0) position += n
                    return n
                }
            }
            val buf = ByteArray(65536)
            ZipInputStream(source.buffered(65536)).use { zip ->
                var last = -1
                while (true) {
                    coroutineContext.ensureActive()
                    val entry = zip.nextEntry ?: break
                    val path = File(staging,entryName(entry.name))
                    when (entry.name[0]) {
                        'd' -> { if (!path.isDirectory) check(path.mkdirs()) { "Cannot create " + path.name } }
                        'l' -> {
                            val target = zip.readBytes().toString(Charsets.UTF_8)
                            links.add(path to target)
                        }
                        else -> {
                            path.parentFile!!.mkdirs()
                            path.outputStream().use { out ->
                                while (true) {
                                    val n = zip.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                }
                            }
                            Os.chmod(path.path, if (entry.name[0]=='x') 448 else 384)
                        }
                    }
                    val percent = (source.position * 100 / length).toInt().coerceIn(0,99)
                    if (percent != last) { progress(percent/100f); last = percent }
                }
            }
            // Create symlinks last, so no extracted file can be written through one.
            for ((path,target) in links) {
                path.parentFile!!.mkdirs()
                Os.symlink(target,path.path)
            }
            check(File(staging,"usr/bin/Xvnc").isFile) { "Xvnc was not extracted" }
            check(File(staging,"bin/busybox").isFile) { "BusyBox was not extracted" }
            desktopDefaults(staging)
            File(staging,".litebox-ready").writeText(BuildConfig.ABI)
            if (root.exists()) visit(root,true)
            check(staging.renameTo(root))
            progress(1f)
        } finally {
            if (staging.exists()) visit(staging,true)
        }
    }

    fun setDns() {
        val net = context.getSystemService(ConnectivityManager::class.java) ?: return
        val names = net.getLinkProperties(net.activeNetwork)?.dnsServers.orEmpty()
        val etc = File(root,"etc")
        if (!OsConstants.S_ISDIR(Os.lstat(etc.path).st_mode)) return
        val file = File(etc,"resolv.conf")
        val fd = Os.open(file.path, OsConstants.O_NOFOLLOW or OsConstants.O_WRONLY or
            OsConstants.O_CREAT or OsConstants.O_TRUNC,384)
        try {
            val data = names.joinToString("") { "nameserver " + it.hostAddress + "\n" }.toByteArray()
            var offset = 0
            while (offset < data.size) offset += Os.write(fd,data,offset,data.size-offset)
        } finally {
            Os.close(fd)
        }
    }
}
