package dev.litebox

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

private val ink=Color(0xff101820)
private val card=Color(0xff192630)
private val mint=Color(0xff94f4ce)
private val faint=Color(0xffa9bdc9)
private val warn=Color(0xffffaca9)
private val white=Color(0xfff5f9fc)
private val themes=darkColorScheme(primary=mint, onPrimary=ink, surface=card,
    onSurface=white,background=ink,onBackground=white,secondary=Color(0xff8ab5ff),error=warn)
private val names=linkedMapOf("icewm" to "IceWM","xfce" to "XFCE","lxqt" to "LXQt")

class MainActivity : ComponentActivity() {
    private lateinit var manager: SandboxManager
    private var afterPermission: SessionConfig?=null
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        afterPermission?.let { manager.install(start=it) }
        afterPermission=null
    }
    private fun startSession(config: SessionConfig) {
        if (Build.VERSION.SDK_INT>=33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
            afterPermission=config
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else manager.install(start=config)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        manager=SandboxManager(applicationContext)
        setContent {
            val state by manager.state.collectAsState()
            val bars=remember { WindowCompat.getInsetsController(window, window.decorView) }
            LaunchedEffect(state.active) {
                val all=WindowInsetsCompat.Type.systemBars()
                if(state.active) {
                    requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    bars.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    bars.hide(all)
                } else {
                    requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    bars.show(all)
                }
            }
            MaterialTheme(colorScheme=themes) {
                Surface(Modifier.fillMaxSize(),color=ink) {
                    if(state.active) Desktop(manager)
                    else Home(manager,state,::startSession)
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) manager.stop()
    }
    override fun onDestroy() { manager.close(); super.onDestroy() }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::manager.isInitialized && (level>=10 || level==5)) {
            manager.screen.release()
            if (manager.state.value.active) manager.input { refresh() }
        }
    }
}

@Composable private fun Home(manager: SandboxManager, state: State, start: (SessionConfig)->Unit) {
    val context=LocalContext.current
    val pref=remember { context.getSharedPreferences("litebox",Context.MODE_PRIVATE) }
    var config by remember { mutableStateOf(SessionConfig(pref.getString("desktop","icewm") ?: "icewm",pref.getBoolean("hd",false))) }
    var settings by remember { mutableStateOf(false) }
    var modal by remember { mutableStateOf(if(pref.getBoolean("warning",false)) "" else "warning") }
    val busy=state.phase.isNotEmpty()
    val canRun=manager.supported && !busy
    fun save(value: SessionConfig) {
        config=value
        pref.edit().putString("desktop",value.desktop).putBoolean("hd",value.hd).apply()
    }
    BackHandler(settings || busy) { if (busy) manager.stop() else settings=false }
    Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.TopCenter) {
        Column(Modifier.widthIn(max=560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(22.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Image(painterResource(R.drawable.box_mark),null,Modifier.size(44.dp))
                Text("LiteBox",fontWeight=FontWeight.Bold,fontSize=26.sp)
                Spacer(Modifier.weight(1f))
                Text(if(settings) "SETTINGS" else "ALPINE  3.22",color=mint,fontSize=11.sp,letterSpacing=1.sp)
            }
            Spacer(Modifier.height(26.dp))
            if (settings) {
                Text("Sandbox Settings",fontSize=26.sp,fontWeight=FontWeight.Bold)
                Spacer(Modifier.height(20.dp))
                Caption("Desktop environment")
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    names.forEach { (code,label) ->
                        FilterChip(config.desktop==code, { save(config.copy(desktop=code)) },{ Text(label) })
                    }
                }
                Caption(if(manager.needsDownload(config.desktop))
                    "Downloads additional packages on first use. Connect to Wi-Fi before starting."
                    else "Installed with Alpine. IceWM uses the least memory.")
                Spacer(Modifier.height(22.dp))
                Caption("Display resolution")
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    FilterChip(!config.hd,{ save(config.copy(hd=false)) },{Text("720p")})
                    FilterChip(config.hd,{ save(config.copy(hd=true)) },{Text("1080p")})
                }
                val ram=remember {
                    val info=ActivityManager.MemoryInfo()
                    context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
                    Formatter.formatShortFileSize(context,info.totalMem)
                }
                Caption("Device RAM · $ram\nUse 720p and IceWM for 2–4 GB phones. Android manages memory and PRoot has no hard RAM limit.")
                Spacer(Modifier.height(24.dp))
                Button({settings=false},Modifier.fillMaxWidth().height(52.dp)) {Text("Done")}
                TextButton({modal="reset"},Modifier.fillMaxWidth(),enabled=state.ready && canRun) {Text("Reset rootfs",color=warn)}
            } else {
                Surface(shape=RoundedCornerShape(24.dp),color=card) {
                    Column {
                        Vista()
                        Column(Modifier.padding(20.dp)) {
                            Text("Alpine Linux",fontWeight=FontWeight.SemiBold,fontSize=24.sp)
                            Caption(names[config.desktop]+"  ·  "+config.resolution.replace("x"," × ")+"  ·  "+BuildConfig.ABI)
                            Spacer(Modifier.height(20.dp))
                            if (busy) {
                                Text(state.phase,color=mint)
                                Spacer(Modifier.height(12.dp))
                                val p=state.progress
                                if(p!=null) {
                                    LinearProgressIndicator(progress={p},modifier=Modifier.fillMaxWidth())
                                    Caption((p*100).toInt().toString()+"% extracted")
                                } else LinearProgressIndicator(Modifier.fillMaxWidth())
                                TextButton({manager.stop()}) {Text("Cancel")}
                            } else {
                                Button({
                                    if (manager.needsDownload(config.desktop)) modal="download" else start(config)
                                },Modifier.fillMaxWidth().height(54.dp), enabled=canRun,shape=RoundedCornerShape(15.dp)) {
                                    Text("Start Sandbox",fontWeight=FontWeight.Bold,fontSize=17.sp)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Caption("Storage used")
                    Spacer(Modifier.weight(1f))
                    Text(if(state.bytes<0) "Measuring…" else Formatter.formatShortFileSize(context,state.bytes),color=white)
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color=card)
                TextButton({settings=true},Modifier.fillMaxWidth(),enabled=!busy) {
                    Text("Sandbox Settings",Modifier.weight(1f),color=white,fontSize=16.sp)
                    Text("›",fontSize=24.sp)
                }
                HorizontalDivider(color=card)
                TextButton({ if(state.ready) modal="reset" else manager.install() },Modifier.fillMaxWidth(),enabled=canRun) {
                    Text(if(state.ready) "Reset Alpine" else "Install Alpine",Modifier.weight(1f),color=if(state.ready) warn else mint,fontSize=16.sp)
                    Text("›",fontSize=24.sp)
                }
                Spacer(Modifier.height(14.dp))
                if(!manager.supported) Text("Unsupported CPU. This build requires "+BuildConfig.ABI+".",color=warn)
                else Caption(if(state.ready) "Rotate your phone for the desktop. Save before leaving LiteBox."
                    else "First start unpacks the included desktop. Allow at least 1 GB of free space.")
            }
        }
    }
    if(modal!="") {
        val first=modal=="warning"
        val reset=modal=="reset"
        AlertDialog(onDismissRequest={if(!first) modal=""},title={Text(when {
            first -> "Before you start"
            reset -> "Reset Alpine?"
            else -> "Install "+names[config.desktop]+"?"
        })},text={Text(when {
            first -> "PRoot is not a security sandbox. Do not run untrusted code.\n\nLiteBox runs Linux with this app’s Android permissions. Closing the desktop ends all running apps."
            reset -> "This deletes all files and packages inside LiteBox and reinstalls the bundled desktop. This cannot be undone."
            else -> "This desktop needs an internet connection and extra storage the first time. IceWM works offline."
        })},confirmButton={
            TextButton({
                modal=""
                when {
                    first -> pref.edit().putBoolean("warning",true).apply()
                    reset -> {settings=false; save(SessionConfig()); manager.install(reset=true)}
                    else -> start(config)
                }
            }) {Text(if(first) "I understand" else if(reset) "Delete and reinstall" else "Install and start",color=if(reset) warn else mint)}
        },dismissButton={if(!first) TextButton({modal=""}) {Text("Cancel")}})
    }
    if(state.error!=null && modal=="") AlertDialog(onDismissRequest=manager::dismissError,
        title={Text("LiteBox couldn’t start")}, text={Text(state.error.takeLast(650),Modifier.verticalScroll(rememberScrollState()))},
        confirmButton={TextButton(manager::dismissError) {Text("Close")}})
}

@Composable private fun Caption(value: String) {
    Text(value,color=faint,fontSize=14.sp,lineHeight=21.sp)
}

@Composable private fun Vista() {
    Canvas(Modifier.fillMaxWidth().height(158.dp)) {
        val w=size.width; val h=size.height
        drawRect(Brush.linearGradient(listOf(Color(0xff22395e),Color(0xff416890))))
        drawCircle(Color(0xffb8ffe1),h*.22f,Offset(w*.74f,h*.39f))
        fun ridge(color: Color,vararg points: Pair<Float,Float>) {
            val path=Path().apply {
                moveTo(0f,h)
                for((x,y) in points) lineTo(x*w,y*h)
                lineTo(w,h); close()
            }
            drawPath(path,color)
        }
        ridge(Color(0xff6299ae),0f to .7f,.19f to .34f,.33f to .59f,.55f to .14f,.86f to .82f,1f to .44f)
        ridge(Color(0xff305369),0f to .48f,.28f to .83f,.47f to .47f,.68f to .78f,.91f to .36f,1f to .54f)
        ridge(Color(0xff1f3947),0f to .84f,.2f to .66f,.46f to .94f,.85f to .62f,1f to .82f)
        val left=w*.10f; val top=h*.18f; val ww=w*.36f
        drawRoundRect(Color(0xef14222e),Offset(left,top),Size(ww,h*.55f),CornerRadius(12.dp.toPx()))
        repeat(3){ drawCircle(if(it==0) mint else faint,2.5.dp.toPx(),Offset(left+16.dp.toPx()+it*9.dp.toPx(),top+h*.105f)) }
        repeat(3){drawRoundRect(if(it==0) mint else Color(0xff628594),Offset(left+ww*.12f,top+h*(.22f+it*.1f)),Size(ww*(.69f-.13f*it),h*.037f),CornerRadius(9f))}
    }
}

@Composable private fun Desktop(manager: SandboxManager) {
    val context=LocalContext.current
    val view=remember { DesktopView(context,manager) }
    var compact by remember {mutableStateOf(false)}
    var drawer by remember {mutableStateOf(false)}
    var ctrl by remember {mutableStateOf(false)}
    var alt by remember {mutableStateOf(false)}
    var zoom by remember {mutableStateOf(false)}
    var pad by remember {mutableStateOf(false)}
    var stop by remember {mutableStateOf(false)}
    val keyboard=LocalSoftwareKeyboardController.current
    val ime=WindowInsets.ime.getBottom(LocalDensity.current)>0
    val controlsHeight=if(compact) 36.dp else 48.dp
    BackHandler { if(drawer) drawer=false else if(ime) keyboard?.hide() else stop=true }
    Box(Modifier.fillMaxSize().background(Color.Black).imePadding()) {
        AndroidView(factory={view},modifier=Modifier.fillMaxSize().padding(bottom=controlsHeight))
        Surface(Modifier.align(Alignment.BottomCenter).padding(horizontal=4.dp).height(controlsHeight),
            color=ink.copy(alpha=.96f),shape=RoundedCornerShape(22.dp),tonalElevation=3.dp) {
            Row(Modifier.padding(horizontal=3.dp),verticalAlignment=Alignment.CenterVertically) {
                Tool(if(compact) "Tools" else "−") { compact=!compact }
                if(!compact) {
                    Row(Modifier.weight(1f,fill=false).horizontalScroll(rememberScrollState()),
                        verticalAlignment=Alignment.CenterVertically) {
                        Tool("Apps") {drawer=true}
                        Tool(if(ime) "Hide keys" else "Keyboard") { if(ime) keyboard?.hide() else view.keyboard() }
                        Tool(if(pad) "Trackpad" else "Touch",pad) {pad=!pad; view.trackpad=pad}
                        Tool(if(zoom) "Fit" else "Zoom",zoom) { zoom=!zoom; view.zoom(zoom) }
                        Tool("Ctrl",ctrl) { ctrl=!ctrl; view.ctrl=ctrl }
                        Tool("Alt",alt) { alt=!alt; view.alt=alt }
                        Tool("Esc") {view.press(0xff1b)}
                        Tool("Tab") {view.press(0xff09)}
                    }
                }
                Tool("Stop",danger=true) {stop=true}
            }
        }
        if(drawer) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(.35f)).clickable {drawer=false})
            Surface(Modifier.align(Alignment.CenterStart).padding(12.dp).width(254.dp),shape=RoundedCornerShape(20.dp)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text("Applications",fontSize=20.sp,fontWeight=FontWeight.Bold)
                    for((token,label) in listOf("files" to "File Manager","edit" to "Text Editor","web" to "NetSurf Browser","term" to "Terminal")) {
                        TextButton({manager.launchApp(token); drawer=false; view.requestFocus()},Modifier.fillMaxWidth()) {
                            Text(label,Modifier.weight(1f)); Text("↗")
                        }
                    }
                    Caption("Tap to click. Hold to right-click. Two fingers scroll or pan a zoomed view. In trackpad mode, double-tap and drag to move a window.")
                }
            }
        }
    }
    if(stop) AlertDialog(onDismissRequest={stop=false}, title={Text("Stop sandbox?")},
        text={Text("Unsaved work in Linux apps will be lost.")},
        confirmButton={TextButton({manager.stop()}){Text("Stop",color=warn)}},
        dismissButton={TextButton({stop=false}){Text("Keep running")}})
}

@Composable private fun Tool(label: String,selected: Boolean=false,danger: Boolean=false,action: ()->Unit) {
    TextButton(onClick=action,contentPadding=PaddingValues(horizontal=7.dp),
        modifier=Modifier.defaultMinSize(minWidth=46.dp).height(46.dp),
        colors=ButtonDefaults.textButtonColors(containerColor=if(selected) mint else Color.Transparent,
            contentColor=if(danger) warn else if(selected) ink else white)) {
        Text(label,maxLines=1,fontSize=14.sp)
    }
}
