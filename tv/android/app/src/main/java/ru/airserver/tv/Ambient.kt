package ru.airserver.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Decorative layer, isolated from the foreground display list and remote input.
 * The motion is a function of elapsed time. Slow frames never build up a queue.
 */
internal class Ambient(context: Context,wallpaper:android.graphics.Bitmap?) : View(context) {
    var wallpaper = wallpaper
        set(value){ field=value;invalidate() }
    private val bounds=RectF(0f,0f,1600f,900f)
    private val scenery=Paint(Paint.FILTER_BITMAP_FLAG)
    private val base = Color.rgb(16, 18, 20)
    private val amber = Color.rgb(255, 120, 42)
    private val ice = Color.rgb(76, 206, 223)
    private val gold = Color.rgb(255, 188, 99)
    private val center = Color.rgb(255, 248, 230)
    private val pigment = Paint(Paint.ANTI_ALIAS_FLAG)
    private val beam = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val oval = RectF()
    private val wave = Path()
    private val warmMist = gradient(amber)
    private val coolMist = gradient(ice)
    private val amberMist = gradient(gold)
    private val shade = gradient(base)
    private val warmRibbon = fade(amber)
    private val coolRibbon = fade(ice)
    private val start = SystemClock.uptimeMillis()
    private var home = true
    private var mode = 0
    private var active = false
    private var scheduled = false
    private val nextFrame = Runnable {
        scheduled = false
        if (active && mode != 2 && isAttachedToWindow) invalidate()
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isFocusable = false
    }

    fun configure(home: Boolean, mode: Int, active: Boolean) {
        if (this.home == home && this.mode == mode && this.active == active) return
        this.home = home
        this.mode = mode
        this.active = active
        stopFrame()
        invalidate()
    }

    private fun stopFrame() {
        if (scheduled) removeCallbacks(nextFrame)
        scheduled = false
    }

    override fun onDetachedFromWindow() {
        active = false
        stopFrame()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(base)
        val now = SystemClock.uptimeMillis()
        val t = (now - start) * .001
        val scale = minOf(width / 1600f, height / 900f)
        canvas.save()
        canvas.translate((width - scale * 1600f) * .5f, (height - scale * 900f) * .5f)
        canvas.scale(scale, scale)
        canvas.clipRect(0f, 0f, 1600f, 900f)
        if(home)wallpaper?.let { canvas.drawBitmap(it,null,bounds,scenery) }
        if (!active || mode == 2 || !ValueAnimator.areAnimatorsEnabled()) {
            canvas.restore()
            stopFrame()
            return
        }
        if(home&&wallpaper!=null){
            canvas.translate(877f,93f)
            canvas.scale(.62f,.60f)
            swarm(canvas,t,.9f)
            if(mode==0){
                orbit(canvas,t,285f,93f,-21f,.4,14.0,ice,.65f)
                orbit(canvas,t,282f,116f,20f,1.3,-17.0,amber,.67f)
            }else{
                canvas.scale(.68f,1f)
                ribbon(canvas,t,1,amber,.48f)
                ribbon(canvas,t+.9,-1,ice,.55f)
            }
        }else atmosphere(canvas, t)
        canvas.restore()
        // A maximum of about 30 background updates a second. The foreground
        // accepts input independently and animates at the display refresh rate.
        if (!scheduled) {
            val cost = SystemClock.uptimeMillis() - now
            scheduled = postDelayed(nextFrame, maxOf(1L, 32L - cost))
        }
    }

    private fun gradient(color: Int) = RadialGradient(
        0f, 0f, 1f, intArrayOf(color, Color.argb(85, Color.red(color), Color.green(color), Color.blue(color)), color and 0xffffff),
        floatArrayOf(0f, .52f, 1f), Shader.TileMode.CLAMP
    )

    private fun fade(color: Int) = LinearGradient(
        -480f, 0f, 480f, 0f, intArrayOf(color and 0xffffff, color, color, color and 0xffffff),
        floatArrayOf(0f, .12f, .88f, 1f), Shader.TileMode.CLAMP
    )

    private fun haze(c: Canvas, x: Float, y: Float, radius: Float, shader: Shader, a: Float) {
        c.save()
        c.translate(x, y)
        c.scale(radius, radius)
        pigment.shader = shader
        pigment.alpha = (a * 255f).toInt()
        c.drawRect(-1f, -1f, 1f, 1f, pigment)
        pigment.shader = null
        c.restore()
    }

    private fun bead(c: Canvas, x: Float, y: Float, radius: Float, color: Int, a: Float) {
        pigment.color = color
        pigment.alpha = (a * 255f).toInt()
        c.drawCircle(x, y, radius, pigment)
    }

    private fun flare(c: Canvas, x: Float, y: Float, size: Float, color: Int, a: Float) {
        val glow = when (color) { amber -> warmMist; ice -> coolMist; else -> amberMist }
        haze(c, x, y, 11 * size, glow, a * .44f)
        bead(c, x, y, size * 2.35f, color, a * .2f)
        bead(c, x, y, size * 1.35f, color, a * .84f)
        bead(c, x, y, size * .73f, center, a)
    }

    private fun orbit(c: Canvas, t: Double, a: Float, b: Float, tilt: Float,
                      phase: Double, period: Double, color: Int, power: Float) {
        c.save()
        c.rotate(tilt)
        oval.set(-a, -b, a, b)
        beam.color = color
        beam.alpha = (79 * power).toInt()
        beam.strokeWidth = 1.2f
        c.drawOval(oval, beam)
        val angle = phase + (t % abs(period)) * 2 * Math.PI / period
        val dir = if (period > 0) 1 else -1
        for (n in 0..1) {
            val h = angle + n * Math.PI
            val strength = power * if (n == 0) 1f else .82f
            for (i in 0..15) {
                val at = h - dir * i * .066
                val startDeg = Math.toDegrees(if (dir > 0) at - .069 else at).toFloat()
                val weight = 1f - i / 16f
                beam.alpha = (strength * 31f * weight).toInt()
                beam.strokeWidth = 9f * weight
                c.drawArc(oval, startDeg, 3.953f, false, beam)
                beam.alpha = (strength * 240f * weight).toInt()
                beam.strokeWidth = 1f + 2f * weight
                c.drawArc(oval, startDeg, 3.953f, false, beam)
            }
            flare(c, a * cos(h).toFloat(), b * sin(h).toFloat(), 3.7f, color, strength)
            val follower = h - dir * .21
            bead(c, a * cos(follower).toFloat(), b * sin(follower).toFloat(), 1.9f, center, strength * .78f)
        }
        c.restore()
    }

    private fun swarm(c: Canvas, t: Double, power: Float) {
        for (i in 0..63) {
            val angle = i * 2.39996 + t * (.07 + .013 * (i % 7))
            val x = (240 + i * 47 % 118) * cos(angle).toFloat()
            val y = (105 + i * 19 % 109) * sin(angle).toFloat()
            val q = .55f + .4f * sin(t * 1.6 + i * 7).toFloat()
            bead(c, x, y, .8f + 1.3f * q, if (i % 3 == 0) ice else gold, q * power * .77f)
        }
    }

    private fun waveY(x: Float, t: Double, k: Int, side: Int): Float =
        (side * (86 * sin(x * .007 + t * .88 + k * .095) + 51 * sin(x * .012 - t * .69 + k * .048))
            + k * 7 + 25 * sin(t * .6 + k * .32)).toFloat()

    private fun ribbon(c: Canvas, t: Double, side: Int, color: Int, power: Float) {
        beam.shader = if (side > 0) warmRibbon else coolRibbon
        for (k in -7..7) {
            wave.rewind()
            val baseY = k * 7 + 25 * sin(t * .6 + k * .32)
            val first = t * .88 + k * .095
            val second = -t * .69 + k * .048
            for (x in -480..480 step 12) {
                val y = (side * (86 * sin(x * .007 + first) + 51 * sin(x * .012 + second)) + baseY).toFloat()
                if (x == -480) wave.moveTo(-480f, y) else wave.lineTo(x.toFloat(), y)
            }
            val strength = 1f - abs(k) / 8f
            beam.alpha = (power * (25f + 112f * strength)).toInt()
            beam.strokeWidth = 1.1f
            c.drawPath(wave, beam)
            if (k == 0) {
                beam.alpha = (power * 36).toInt()
                beam.strokeWidth = 8f
                c.drawPath(wave, beam)
                beam.alpha = (power * 237).toInt()
                beam.strokeWidth = 2.4f
                c.drawPath(wave, beam)
                for (j in 0..3) {
                    val x = side * (((t * 105 + j * 240) % 960) - 480).toFloat()
                    val a = power * ((480f - abs(x)) / 103f).coerceIn(0f, 1f)
                    flare(c, x, waveY(x, t, k, side), 3.3f, color, a)
                }
            }
        }
        beam.shader = null
    }

    private fun atmosphere(c: Canvas, t: Double) {
        val p = if (home) 1f else .4f
        haze(c, 1000f + 360 * sin(t * .24).toFloat(), 140f + 60 * sin(t * .37).toFloat(), 465f, warmMist, .075f)
        haze(c, 1280f + 250 * cos(t * .32).toFloat(), 640f + 80 * sin(t * .34).toFloat(), 410f, coolMist, .07f)
        c.save()
        if (home) c.translate(423f, 401f) else {
            c.translate(300f, 466f)
            c.scale(.69f, .7f)
        }
        haze(c, -135f + 125 * cos(t * .41).toFloat(), 18f + 57 * sin(t * .56).toFloat(), 304f, warmMist, .26f * p)
        haze(c, 142f + 94 * sin(t * .43).toFloat(), 33f + 69 * cos(t * .73).toFloat(), 294f, coolMist, .23f * p)
        swarm(c, t, p)
        if (mode == 0) {
            orbit(c, t, 367f, 110f, -18f + 6 * sin(t * .54).toFloat(), .44, 11.0, amber, p)
            orbit(c, t, 347f, 106f, 23f + 5 * sin(t * .42).toFloat(), 2.59, -15.0, ice, p * .9f)
            orbit(c, t, 304f, 168f, 4f + 12 * sin(t * .32).toFloat(), 1.9, 19.0, gold, p * .63f)
        } else {
            c.scale(.81f, 1f)
            ribbon(c, t, 1, amber, p)
            ribbon(c, t + .9, -1, ice, p * .78f)
        }
        c.restore()
        if (home) {
            haze(c, 117f, 328f, 95f, shade, .95f)
            haze(c, 117f, 520f, 95f, shade, .95f)
        }
    }
}
