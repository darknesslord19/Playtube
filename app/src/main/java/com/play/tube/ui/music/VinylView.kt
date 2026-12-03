package com.play.tube.ui.music

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.sin

/**
 * "Darknes düzen 2": a coloured vinyl record that spins while playing (with
 * inertia), slightly shrinks when paused, and a small sound-wave under it.
 * The record colour is the user's choice or taken from the song cover.
 */
class VinylView(context: Context) : View(context) {

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var discColor = 0xFFC2185B.toInt()
        set(v) { field = v; invalidate() }
    var accent = 0xFF8B7CF6.toInt()

    private var angle = 0f
    private var velocity = 0f
    private var target = 0f
    private var last = 0L
    private var level = 0f      // 0..1 how "alive" the wave is
    private var scale = 1f
    var playing = false
        private set

    fun setPlaying(on: Boolean) {
        playing = on
        target = if (on) 120f else 0f
        last = android.os.SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    override fun onMeasure(w: Int, h: Int) {
        val ww = MeasureSpec.getSize(w)
        val hh = MeasureSpec.getSize(h)
        val s = if (hh > 0) minOf(ww, hh) else ww
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val now = android.os.SystemClock.uptimeMillis()
        val dt = ((now - last) / 1000f).coerceIn(0f, 0.05f)
        last = now
        velocity = if (velocity < target) minOf(target, velocity + 160f * dt) else maxOf(target, velocity - 110f * dt)
        angle = (angle + velocity * dt) % 360f
        level += ((if (playing) 1f else 0f) - level) * minOf(1f, dt * 4f)
        scale += ((if (playing) 1f else 0.92f) - scale) * minOf(1f, dt * 6f)

        val w = width.toFloat()
        val waveH = 22 * d
        val r = minOf(w, height - waveH - 10 * d) / 2f * scale
        val cx = w / 2f
        val cy = (height - waveH - 10 * d) / 2f

        // shadow
        p.color = 0x55000000
        p.setShadowLayer(22 * d, 0f, 12 * d, 0x88000000.toInt())
        c.drawCircle(cx, cy, r, p)
        p.clearShadowLayer()

        c.save(); c.rotate(angle, cx, cy)
        // disc body: colour lit from the top-left
        val light = ColorUtils.blendARGB(discColor, Color.WHITE, 0.28f)
        val dark = ColorUtils.blendARGB(discColor, Color.BLACK, 0.45f)
        p.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.35f, r * 1.4f, intArrayOf(light, discColor, dark), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p); p.shader = null
        // grooves
        p.style = Paint.Style.STROKE; p.strokeWidth = 0.7f * d
        var g = r - 4 * d; var i = 0
        while (g > r * 0.36f) {
            p.color = if (i % 3 == 0) 0x26000000 else 0x14000000
            c.drawCircle(cx, cy, g, p); g -= 3.2f * d; i++
        }
        p.style = Paint.Style.FILL
        // a faint mark so the turning is visible
        p.color = 0x1FFFFFFF
        c.drawRoundRect(RectF(cx - 2 * d, cy + r * 0.55f, cx + 2 * d, cy + r * 0.85f), 2 * d, 2 * d, p)
        c.restore()

        // static light reflections
        p.shader = SweepGradient(cx, cy, intArrayOf(0x00FFFFFF, 0x2EFFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x1FFFFFFF, 0x00FFFFFF, 0x00FFFFFF),
            floatArrayOf(0.04f, 0.12f, 0.2f, 0.54f, 0.62f, 0.7f, 1f))
        c.drawCircle(cx, cy, r, p); p.shader = null
        // rim + centre
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = 0x33FFFFFF
        c.drawCircle(cx, cy, r - 0.75f * d, p)
        p.style = Paint.Style.FILL
        p.color = ColorUtils.blendARGB(discColor, Color.BLACK, 0.25f)
        c.drawCircle(cx, cy, r * 0.27f, p)
        p.color = 0xFF0B0B0D.toInt()
        c.drawCircle(cx, cy, r * 0.2f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0x22FFFFFF
        c.drawCircle(cx, cy, r * 0.2f, p); p.style = Paint.Style.FILL

        // sound wave
        val bars = 18; val bw = 3.5f * d; val gap = 3.5f * d
        val total = bars * bw + (bars - 1) * gap
        var x = cx - total / 2
        val base = height - 4 * d
        p.color = accent
        val t = now / 1000f
        for (b in 0 until bars) {
            val wob = (sin(t * (3f + b % 5) + b * 1.7f) + 1f) / 2f
            val hgt = 4 * d + (waveH - 4 * d) * wob * level
            c.drawRoundRect(RectF(x, base - hgt, x + bw, base), bw / 2, bw / 2, p)
            x += bw + gap
        }

        if (velocity > 0.3f || target > 0f || level > 0.02f || kotlin.math.abs(scale - (if (playing) 1f else 0.92f)) > 0.002f) {
            postInvalidateOnAnimation()
        }
    }
}
