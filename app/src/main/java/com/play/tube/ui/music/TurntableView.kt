package com.play.tube.ui.music

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.PathInterpolator

/**
 * "Darknes düzen 1": a record player. The record (with the song cover as its
 * centre label) spins while playing; the tonearm swings onto the record when
 * playback starts and back to its rest when it stops.
 */
class TurntableView(context: Context) : View(context) {

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cover: Bitmap? = null
    private var labelColor = 0xFFC2185B.toInt()
    var accent = 0xFF8B7CF6.toInt()

    // record spin (with inertia) and arm angle (degrees, 0 = rest)
    private var angle = 0f
    private var velocity = 0f
    private var target = 0f
    private var lastFrame = 0L
    private var armAngle = 0f
    private var armAnim: ValueAnimator? = null
    var playing = false
        private set

    fun setCover(bmp: Bitmap?, color: Int) {
        cover = bmp
        labelColor = color
        invalidate()
    }

    fun setPlaying(on: Boolean, animate: Boolean = true) {
        if (on == playing && armAnim == null && (armAngle == if (on) ARM_PLAY else 0f)) return
        playing = on
        armAnim?.cancel()
        val end = if (on) ARM_PLAY else 0f
        if (!animate) {
            armAngle = end; target = if (on) RPM_DEG else 0f; velocity = target; invalidate(); tick(); return
        }
        // Start: the arm moves over first, then the record spins up.
        // Stop: the record slows down while the arm lifts away.
        if (!on) target = 0f
        armAnim = ValueAnimator.ofFloat(armAngle, end).apply {
            duration = 900
            interpolator = PathInterpolator(0.45f, 0.05f, 0.2f, 1f)
            addUpdateListener { armAngle = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    armAnim = null
                    if (playing) { target = RPM_DEG; tick() }
                }
            })
            start()
        }
        tick()
    }

    private fun tick() {
        lastFrame = android.os.SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val s = if (h > 0) minOf(w, (h * 1.03f).toInt()) else w
        setMeasuredDimension(s, (s * 0.97f).toInt())
    }

    override fun onDraw(c: Canvas) {
        // physics
        val now = android.os.SystemClock.uptimeMillis()
        val dt = ((now - lastFrame) / 1000f).coerceIn(0f, 0.05f)
        lastFrame = now
        val acc = 260f * dt
        velocity = if (velocity < target) minOf(target, velocity + acc) else maxOf(target, velocity - acc * 0.8f)
        angle = (angle + velocity * dt) % 360f

        val w = width.toFloat(); val h = height.toFloat()
        val r = 26 * d
        // deck
        val deck = RectF(0f, 0f, w, h)
        p.shader = LinearGradient(0f, 0f, w, h, intArrayOf(0xFF2B2B31.toInt(), 0xFF141417.toInt(), 0xFF1E1E23.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(deck, r, r, p)
        p.shader = LinearGradient(0f, 0f, 0f, h * 0.45f, 0x1FFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRoundRect(deck, r, r, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x1FFFFFFF
        c.drawRoundRect(RectF(d / 2, d / 2, w - d / 2, h - d / 2), r, r, p)
        p.style = Paint.Style.FILL

        // platter + record
        val cx = w * 0.42f; val cy = h * 0.44f; val pr = w * 0.37f
        p.color = 0x66000000; c.drawCircle(cx, cy + 6 * d, pr, p)
        p.shader = RadialGradient(cx, cy, pr, intArrayOf(0xFF2B2B30.toInt(), 0xFF3A3A41.toInt(), 0xFF18181C.toInt()), floatArrayOf(0.9f, 0.96f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, pr, p); p.shader = null
        val rr = pr - 7 * d
        p.color = 0xFF0D0D0F.toInt(); c.drawCircle(cx, cy, rr, p)
        // grooves
        p.style = Paint.Style.STROKE; p.strokeWidth = 0.6f * d
        var g = rr - 3 * d
        var i = 0
        while (g > rr * 0.38f) {
            p.color = if (i % 2 == 0) 0x14FFFFFF else 0x0AFFFFFF
            c.drawCircle(cx, cy, g, p); g -= 2.6f * d; i++
        }
        p.style = Paint.Style.FILL
        // light reflections (they stay put while the record turns, like on a real one)
        p.shader = SweepGradient(cx, cy, intArrayOf(0x00FFFFFF, 0x26FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x1AFFFFFF, 0x00FFFFFF, 0x00FFFFFF),
            floatArrayOf(0.05f, 0.13f, 0.21f, 0.55f, 0.63f, 0.71f, 1f))
        c.drawCircle(cx, cy, rr, p); p.shader = null
        // centre label = song cover, turning with the record
        val lr = rr * 0.36f
        c.save(); c.rotate(angle, cx, cy)
        val bmp = cover
        if (bmp != null && !bmp.isRecycled) {
            val sh = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val scale = (lr * 2) / minOf(bmp.width, bmp.height)
            val m = Matrix(); m.setScale(scale, scale)
            m.postTranslate(cx - bmp.width * scale / 2, cy - bmp.height * scale / 2)
            sh.setLocalMatrix(m); p.shader = sh
        } else p.color = labelColor
        c.drawCircle(cx, cy, lr, p); p.shader = null
        p.color = 0x55000000; p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d
        c.drawCircle(cx, cy, lr, p); p.style = Paint.Style.FILL
        c.restore()
        p.shader = RadialGradient(cx - 2 * d, cy - 2 * d, 6 * d, Color.WHITE, 0xFF888888.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, 5 * d, p); p.shader = null

        // LED + label
        val on = playing && armAnim == null
        p.color = if (on) accent else 0xFF333338.toInt()
        if (on) p.setShadowLayer(8 * d, 0f, 0f, accent)
        c.drawCircle(18 * d, h - 16 * d, 3.5f * d, p); p.clearShadowLayer()
        p.color = 0x73FFFFFF; p.textSize = 9.5f * d; p.isFakeBoldText = true; p.letterSpacing = 0.12f
        c.drawText("ÇALIYOR", 27 * d, h - 12.5f * d, p)
        p.isFakeBoldText = false; p.letterSpacing = 0f

        // tonearm
        val px = w - 0.12f * w; val py = 0.12f * w
        val len = h * 0.62f
        c.save(); c.rotate(armAngle, px, py)
        p.shader = LinearGradient(0f, py - 26 * d, 0f, py - 6 * d, 0xFF5A5A62.toInt(), 0xFF26262A.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(px - 10 * d, py - 28 * d, px + 10 * d, py - 8 * d), 5 * d, 5 * d, p)
        p.shader = LinearGradient(px - 3 * d, 0f, px + 3 * d, 0f, intArrayOf(0xFF8E8E96.toInt(), 0xFFEDEDF0.toInt(), 0xFF76767E.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(px - 3 * d, py, px + 3 * d, py + len), 3 * d, 3 * d, p)
        // bend + headshell
        c.save(); c.rotate(28f, px, py + len)
        c.drawRoundRect(RectF(px - 3 * d, py + len - 2 * d, px + 3 * d, py + len + 26 * d), 3 * d, 3 * d, p)
        p.shader = LinearGradient(0f, py + len + 18 * d, 0f, py + len + 44 * d, 0xFF3A3A41.toInt(), 0xFF141417.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(px - 10 * d, py + len + 18 * d, px + 10 * d, py + len + 44 * d), 4 * d, 4 * d, p)
        c.restore()
        p.shader = RadialGradient(px - 6 * d, py - 6 * d, 26 * d, intArrayOf(0xFF9A9AA2.toInt(), 0xFF3C3C43.toInt(), 0xFF202024.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(px, py, 20 * d, p)
        p.shader = RadialGradient(px - 2 * d, py - 2 * d, 8 * d, 0xFFF0F0F2.toInt(), 0xFF8A8A90.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(px, py, 7 * d, p); p.shader = null
        c.restore()

        if (velocity > 0.5f || target > 0f || armAnim != null) postInvalidateOnAnimation()
    }

    companion object {
        private const val RPM_DEG = 200f   // 33⅓ rpm
        private const val ARM_PLAY = 28f
    }
}
