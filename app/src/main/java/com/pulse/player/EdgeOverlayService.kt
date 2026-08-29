package com.pulse.player

import android.app.Service
import android.content.Intent
import android.graphics.*
import android.os.IBinder
import android.os.Build
import android.util.DisplayMetrics
import android.provider.Settings
import android.view.*
import kotlin.math.*

class EdgeOverlayService : Service() {
    private var wm: WindowManager? = null
    private var view: EdgeView? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }
    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        view = EdgeView().also { v ->
            val bounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                wm!!.maximumWindowMetrics.bounds
            } else {
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm!!.defaultDisplay.getRealMetrics(metrics)
                Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
            }
            val p = WindowManager.LayoutParams(
                bounds.width(), bounds.height(),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0; y = 0
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            }
            wm?.addView(v, p)
        }
    }
    override fun onDestroy() { view?.let { runCatching { wm?.removeView(it) } }; super.onDestroy() }

    inner class EdgeView : View(this) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private var phase = 0f
        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val s = AppStateStore(context)
            val w = s.outsideEdgeLightingWidth * resources.displayMetrics.density
            paint.strokeWidth = w
            paint.alpha = (255 * s.outsideEdgeLightingIntensity).toInt()
            val rect = RectF(w/2, w/2, width-w/2, height-w/2)
            val style = s.outsideEdgeLightingStyle
            val base = s.outsideEdgeLightingColor
            if (style == "Multicolor") {
                paint.shader = SweepGradient(width/2f, height/2f, intArrayOf(Color.CYAN,Color.MAGENTA,Color.YELLOW,Color.GREEN,Color.CYAN), null)
            } else paint.shader = null
            paint.color = base
            when(style) {
                "Beat Flash" -> { val hit = if ((phase * 8f).toInt() % 2 == 0) 1f else .18f; paint.alpha=(255*s.outsideEdgeLightingIntensity*hit).toInt(); paint.strokeWidth=w*(1.2f+hit*.8f); c.drawRoundRect(rect,42f,42f,paint) }
                "Glow" -> { paint.maskFilter = BlurMaskFilter(w*1.8f, BlurMaskFilter.Blur.NORMAL); c.drawRoundRect(rect, 42f,42f,paint); paint.maskFilter=null }
                "Echo" -> repeat(3) { i -> paint.alpha=(90/(i+1)); paint.strokeWidth=w*(1+i*.8f); c.drawRoundRect(rect,42f,42f,paint) }
                "Eclipse" -> { paint.strokeCap=Paint.Cap.ROUND; val path=Path().apply{addRoundRect(rect,42f,42f,Path.Direction.CW)}; val pm=PathMeasure(path,false); val seg=Path(); val start=(phase%1f)*pm.length; pm.getSegment(start, min(pm.length,start+pm.length*.22f),seg,true); c.drawPath(seg,paint) }
                "Spotlight" -> { paint.strokeWidth=w*2.2f; paint.alpha=210; val y=(height*(phase%1f)); c.drawLine(w,y,width*.18f,y,paint); c.drawLine(width-w,height-y,width*.82f,height-y,paint) }
                "Bubble" -> repeat(12){i-> val a=phase*6.28f+i; val x=if(i%2==0) w*2 else width-w*2; val y=((i*97f+phase*height)%height); paint.style=Paint.Style.FILL; c.drawCircle(x,y,w*(1.1f+.4f*sin(a)),paint); paint.style=Paint.Style.STROKE }
                "Heart" -> repeat(8){i-> val y=((i*143f+phase*height)%height); paint.style=Paint.Style.FILL; c.drawCircle(if(i%2==0) w*2 else width-w*2,y,w*.8f,paint); paint.style=Paint.Style.STROKE }
                "Glitter","Fireworks" -> repeat(24){i-> val t=(i*37f+phase*400)%height; val x=if(i%2==0) w*1.5f else width-w*1.5f; paint.style=Paint.Style.FILL; c.drawCircle(x,t,if(style=="Fireworks")w*.55f else w*.3f,paint); paint.style=Paint.Style.STROKE }
                else -> c.drawRoundRect(rect,42f,42f,paint)
            }
            phase += .012f * s.outsideEdgeLightingSpeed
            postInvalidateDelayed(16)
        }
    }
}
