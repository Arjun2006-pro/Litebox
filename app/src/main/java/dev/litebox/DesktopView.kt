package dev.litebox

import android.content.Context
import android.graphics.*
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
import kotlin.math.*

class ScreenBuffer : FrameSink {
    @Volatile var w=1280
    @Volatile var h=720
    @Volatile var zoomed=false
    @Volatile private var centerX=0.5f
    @Volatile private var centerY=0.5f
    private var frame: Bitmap?=null
    @Volatile var output: SurfaceHolder?=null
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    @Synchronized override fun resize(w: Int,h: Int) {
        zoomed=false
        centerX=.5f; centerY=.5f
        this.w=w
        this.h=h
        release()
        frame=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565)
    }
    @Synchronized override fun pixels(x: Int,y: Int,w: Int,h: Int,colors: IntArray) {
        val bitmap=frame ?: Bitmap.createBitmap(this.w,this.h,Bitmap.Config.RGB_565).also { frame=it }
        bitmap.setPixels(colors,0,w,x,y,w,h)
    }
    override fun present() {
        val out=output ?: return
        if (!out.surface.isValid) return
        val canvas=runCatching { out.lockCanvas() }.getOrNull() ?: return
        try {
            synchronized(this) {
                canvas.drawColor(Color.BLACK)
                val r=fit(canvas.width,canvas.height)
                frame?.let { canvas.drawBitmap(it,null,r,paint) }
            }
        } finally { runCatching { out.unlockCanvasAndPost(canvas) } }
    }
    // The IME can leave a thin strip of screen. Keep native-width content there.
    fun fit(width: Int,height: Int): RectF {
        val normal=min(width.toFloat()/w,height.toFloat()/h)
        val scale=when {
            zoomed -> max(normal*2f,width.toFloat()/w*1.5f)
            height*2.7f<width -> width.toFloat()/w
            else -> normal
        }
        fun edge(viewport: Int, size: Float, center: Float): Float =
            if (size<=viewport) (viewport-size)/2f
            else (viewport*.5f-size*center).coerceIn(viewport-size,0f)
        val x=edge(width,w*scale,centerX)
        val y=edge(height,h*scale,centerY)
        return RectF(x,y,x+w*scale,y+h*scale)
    }
    fun center(x: Float,y: Float) { centerX=x/w; centerY=y/h }
    fun pan(dx: Float,dy: Float,width: Int,height: Int) {
        val r=fit(width,height)
        centerX=((width*.5f-r.left-dx)/r.width()).coerceIn(0f,1f)
        centerY=((height*.5f-r.top-dy)/r.height()).coerceIn(0f,1f)
    }
    @Synchronized fun release() { frame?.recycle(); frame=null }
}

class DesktopView(context: Context, private val manager: SandboxManager) : SurfaceView(context), SurfaceHolder.Callback {
    private val buffer=manager.screen
    var trackpad=false
    var ctrl=false
    var alt=false
    private var x=buffer.w/2f
    private var y=buffer.h/2f
    private var startX=0f
    private var startY=0f
    private var lastX=0f
    private var lastY=0f
    private var dragged=false
    private var multiple=false
    private var held=false
    private var afterLong=false
    private var scroll=0f
    private var lastTap=0L
    private val slop=ViewConfiguration.get(context).scaledTouchSlop
    private val contextMenu=Runnable {
        if (!multiple && !dragged && !held) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            point(4); point(0); afterLong=true
        }
    }

    init {
        holder.addCallback(this)
        isFocusable=true
        isFocusableInTouchMode=true
        requestFocus()
    }
    override fun surfaceCreated(h: SurfaceHolder) {
        buffer.output=h
        manager.input { refresh() }
    }
    override fun surfaceChanged(h: SurfaceHolder,f: Int,w: Int,height: Int) {
        buffer.center(x,y)
        buffer.present()
        manager.input { refresh() }
    }
    override fun surfaceDestroyed(h: SurfaceHolder) { if(buffer.output===h) buffer.output=null }
    fun zoom(enabled: Boolean) {
        buffer.center(x,y)
        buffer.zoomed=enabled
        buffer.present()
    }
    fun keyboard() {
        requestFocus()
        val ime=context.getSystemService(InputMethodManager::class.java) ?: return
        val visible=androidx.core.view.ViewCompat.getRootWindowInsets(this)
            ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true
        if (visible || height*2.7f<width) ime.hideSoftInputFromWindow(windowToken,0)
        else ime.showSoftInput(this,InputMethodManager.SHOW_IMPLICIT)
    }
    override fun onCheckIsTextEditor()=true
    override fun onCreateInputConnection(info: EditorInfo): InputConnection {
        info.inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        info.imeOptions=EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_FULLSCREEN
        return object : BaseInputConnection(this,true) {
            override fun commitText(text: CharSequence?,newCursorPosition: Int): Boolean {
                if(text!=null) {
                    val s=text.toString()
                    var i=0
                    while(i<s.length) {
                        val c=Character.codePointAt(s,i)
                        press(sym(c))
                        i+=Character.charCount(c)
                    }
                }
                editable?.clear()
                return true
            }
            override fun setComposingText(text: CharSequence?,newCursorPosition: Int): Boolean {
                editable?.clear()
                editable?.append(text ?: "")
                return true
            }
            override fun finishComposingText(): Boolean {
                if (!editable.isNullOrEmpty()) commitText(editable.toString(),1)
                return true
            }
            override fun sendKeyEvent(event: KeyEvent): Boolean = this@DesktopView.dispatchKeyEvent(event)
            override fun performEditorAction(actionCode: Int): Boolean { press(0xff0d); return true }
            override fun deleteSurroundingText(beforeLength: Int,afterLength: Int): Boolean {
                repeat(beforeLength.coerceIn(0,128)) { press(0xff08) }
                repeat(afterLength.coerceIn(0,128)) { press(0xffff) }
                return true
            }
        }
    }
    private fun sym(c: Int)=when(c) {
        8->0xff08; 9->0xff09; 10,13->0xff0d; 27->0xff1b
        in 32..255 -> c
        else -> 0x01000000 or c
    }
    fun press(code: Int) {
        val c=ctrl; val a=alt
        manager.input {
            if(c) key(0xffe3,true)
            if(a) key(0xffe9,true)
            key(code,true); key(code,false)
            if(a) key(0xffe9,false)
            if(c) key(0xffe3,false)
        }
    }
    private val downKeys=mutableMapOf<Int,Int>()
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code=when(e.keyCode) {
            KeyEvent.KEYCODE_DEL -> 0xff08
            KeyEvent.KEYCODE_FORWARD_DEL -> 0xffff
            KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER -> 0xff0d
            KeyEvent.KEYCODE_ESCAPE -> 0xff1b
            KeyEvent.KEYCODE_TAB -> 0xff09
            KeyEvent.KEYCODE_DPAD_LEFT -> 0xff51
            KeyEvent.KEYCODE_DPAD_UP -> 0xff52
            KeyEvent.KEYCODE_DPAD_RIGHT -> 0xff53
            KeyEvent.KEYCODE_DPAD_DOWN -> 0xff54
            KeyEvent.KEYCODE_MOVE_HOME -> 0xff50
            KeyEvent.KEYCODE_MOVE_END -> 0xff57
            KeyEvent.KEYCODE_PAGE_UP -> 0xff55
            KeyEvent.KEYCODE_PAGE_DOWN -> 0xff56
            KeyEvent.KEYCODE_CTRL_LEFT,KeyEvent.KEYCODE_CTRL_RIGHT -> 0xffe3
            KeyEvent.KEYCODE_ALT_LEFT,KeyEvent.KEYCODE_ALT_RIGHT -> 0xffe9
            KeyEvent.KEYCODE_SHIFT_LEFT,KeyEvent.KEYCODE_SHIFT_RIGHT -> 0xffe1
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> 0xffbe+e.keyCode-KeyEvent.KEYCODE_F1
            else -> {
                val ch=e.getUnicodeChar(e.metaState and ((KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_SHIFT_RIGHT_ON) or KeyEvent.META_CAPS_LOCK_ON))
                if (ch<=0) return super.dispatchKeyEvent(e)
                sym(ch)
            }
        }
        if (e.action==KeyEvent.ACTION_DOWN) {
            if (ctrl||alt) press(code) else {
                downKeys[e.keyCode]=code
                manager.input { key(code,true) }
            }
        } else if (e.action==KeyEvent.ACTION_UP) {
            downKeys.remove(e.keyCode)?.let { manager.input { key(it,false) } }
        }
        return true
    }
    private fun point(buttons: Int) {
        val px=x.toInt()
        val py=y.toInt()
        manager.input { pointer(px,py,buttons) }
    }
    private fun absolute(px: Float,py: Float) {
        val r=buffer.fit(width,height)
        x=((px-r.left)*buffer.w/r.width()).coerceIn(0f,buffer.w-1f)
        y=((py-r.top)*buffer.h/r.height()).coerceIn(0f,buffer.h-1f)
    }
    private fun wheel(up: Boolean) { point(if(up) 8 else 16); point(0) }
    private fun mouse(e: MotionEvent): Boolean {
        absolute(e.x,e.y)
        if (e.actionMasked==MotionEvent.ACTION_SCROLL) wheel(e.getAxisValue(MotionEvent.AXIS_VSCROLL)>0)
        else {
            var mask=0
            if (e.buttonState and MotionEvent.BUTTON_PRIMARY!=0) mask=mask or 1
            if (e.buttonState and MotionEvent.BUTTON_SECONDARY!=0) mask=mask or 4
            if (e.buttonState and MotionEvent.BUTTON_TERTIARY!=0) mask=mask or 2
            point(mask)
        }
        return true
    }
    override fun onGenericMotionEvent(e: MotionEvent): Boolean =
        if(e.isFromSource(InputDevice.SOURCE_MOUSE)) mouse(e) else super.onGenericMotionEvent(e)
    override fun onHoverEvent(e: MotionEvent): Boolean =
        if(e.isFromSource(InputDevice.SOURCE_MOUSE)) mouse(e) else super.onHoverEvent(e)
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) return mouse(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestFocus()
                dragged=false; multiple=false; afterLong=false; held=false
                startX=e.x; lastX=e.x; startY=e.y; lastY=e.y
                if (!trackpad) { absolute(e.x,e.y); point(0) }
                if(trackpad && e.eventTime-lastTap in 1..300) { held=true; point(1) }
                postDelayed(contextMenu,ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multiple=true; removeCallbacks(contextMenu)
                if(held) point(0)
                lastX=(e.getX(0)+e.getX(1))/2f
                held=false; scroll=0f; lastY=(e.getY(0)+e.getY(1))/2f
            }
            MotionEvent.ACTION_MOVE -> {
                if (multiple && e.pointerCount>=2) {
                    val avg=(e.getY(0)+e.getY(1))/2f
                    if (buffer.zoomed || height*2.7f<width) {
                        val avgX=(e.getX(0)+e.getX(1))/2f
                        buffer.pan(avgX-lastX,avg-lastY,width,height)
                        lastX=avgX; lastY=avg
                        buffer.present()
                        return true
                    }
                    scroll+=avg-lastY; lastY=avg
                    val threshold=resources.displayMetrics.density*20f
                    while(abs(scroll)>threshold) {
                        wheel(scroll>0)
                        scroll-=threshold*sign(scroll)
                    }
                } else if (!afterLong && !multiple) {
                    if(!dragged && hypot(e.x-startX,e.y-startY)>slop) {
                        dragged=true; removeCallbacks(contextMenu)
                        if(!trackpad) { held=true; point(1) }
                    }
                    if(dragged) {
                        if(trackpad) {
                            val factor=1.4f*buffer.w/width
                            x=(x+(e.x-lastX)*factor).coerceIn(0f,buffer.w-1f)
                            y=(y+(e.y-lastY)*factor).coerceIn(0f,buffer.h-1f)
                            if (buffer.zoomed || height*2.7f<width) {
                                buffer.center(x,y)
                                buffer.present()
                            }
                        } else absolute(e.x,e.y)
                        point(if(held) 1 else 0)
                        lastX=e.x; lastY=e.y
                    }
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(contextMenu)
                if (held) point(0)
                else if (e.actionMasked==MotionEvent.ACTION_UP && !multiple && !afterLong && !dragged) {
                    point(1); point(0); lastTap=e.eventTime; performClick()
                }
                held=false
            }
        }
        return true
    }
}
