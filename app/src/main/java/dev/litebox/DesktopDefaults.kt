package dev.litebox

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import java.io.File

// Only written while staging a fresh installation. Never overwrite user preferences.
internal fun desktopDefaults(stage: File) {
    val home=File(stage,"root")
    File(home,"Templates").mkdirs()
    val image=Bitmap.createBitmap(960,540,Bitmap.Config.ARGB_8888)
    try {
        val canvas=Canvas(image)
        val brush=Paint(Paint.ANTI_ALIAS_FLAG)
        brush.shader=LinearGradient(0f,0f,900f,420f,0xff152a48.toInt(),0xff5289a5.toInt(),Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,960f,540f,brush)
        brush.shader=null
        brush.color=0xffb8ffe1.toInt()
        canvas.drawCircle(722f,152f,77f,brush)
        fun ridge(c: Long,vararg xy: Int) {
            brush.color=c.toInt()
            val path=Path()
            path.moveTo(0f,540f)
            for(i in xy.indices step 2) path.lineTo(xy[i].toFloat(),xy[i+1].toFloat())
            path.lineTo(960f,540f)
            path.close()
            canvas.drawPath(path,brush)
        }
        ridge(0xff6299ae,0,366,198,160,329,294,535,74,783,320,960,174)
        ridge(0xff34566c,0,244,221,417,418,235,600,363,873,184,960,252)
        ridge(0xff213e50,0,433,187,340,459,489,789,307,960,393)
        ridge(0xff192f3c,0,495,314,414,611,501,960,425)
        File(home,".litebox.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG,100,it))
        }
    } finally { image.recycle() }
    val profile=File(home,".config/pcmanfm/default").also { it.mkdirs() }
    File(profile,"desktop-items-0.conf").writeText("""
        [*]
        wallpaper_mode=stretch
        wallpaper_common=1
        wallpaper=/root/.litebox.png
        desktop_bg=#22384b
        desktop_fg=#ffffff
        desktop_shadow=#131f30
        show_trash=0
        show_mounts=0
        show_documents=1
    """.trimIndent()+"\n")
    val gtk=File(home,".config/gtk-3.0").also { it.mkdirs() }
    File(gtk,"settings.ini").writeText("""
        [Settings]
        gtk-font-name=DejaVu Sans 12
        gtk-icon-theme-name=Adwaita
        gtk-enable-animations=false
        gtk-application-prefer-dark-theme=true
    """.trimIndent()+"\n")
}
