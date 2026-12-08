package com.bluesteps.pedometer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

class AnimatedBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val startTime = System.currentTimeMillis()
    private val bgPaint = Paint()
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private data class Particle(val x: Float, val y: Float, val speed: Float, val r: Float, val phase: Float)

    private val particles = listOf(
        Particle(0.14f, 0.20f, 0.018f, 3.2f, 0.5f),
        Particle(0.84f, 0.14f, 0.015f, 2.8f, 1.9f),
        Particle(0.32f, 0.45f, 0.021f, 2.5f, 2.7f),
        Particle(0.76f, 0.58f, 0.016f, 3.5f, 4.0f),
        Particle(0.18f, 0.74f, 0.019f, 2.7f, 5.2f),
        Particle(0.60f, 0.86f, 0.017f, 3.0f, 1.0f),
        Particle(0.90f, 0.38f, 0.023f, 2.4f, 4.4f),
        Particle(0.46f, 0.26f, 0.014f, 2.9f, 2.2f)
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val t = (System.currentTimeMillis() - startTime) / 1000.0

        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#07142B"), Color.parseColor("#040A18"), Color.parseColor("#081B36")),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        drawOrb(canvas, w * (0.25f + 0.18f * sin(t * 0.42).toFloat()), h * (0.20f + 0.08f * cos(t * 0.35).toFloat()), w * 0.65f, Color.argb(68, 0, 210, 255))
        drawOrb(canvas, w * (0.82f + 0.14f * cos(t * 0.38).toFloat()), h * (0.48f + 0.10f * sin(t * 0.31).toFloat()), w * 0.60f, Color.argb(58, 0, 119, 255))
        drawOrb(canvas, w * (0.35f + 0.18f * sin(t * 0.28 + 1.5).toFloat()), h * (0.84f + 0.07f * cos(t * 0.36).toFloat()), w * 0.64f, Color.argb(52, 56, 232, 255))

        val d = resources.displayMetrics.density
        for (p in particles) {
            val py = (((p.y - (t * p.speed).toFloat()) % 1f) + 1f) % 1f
            val px = p.x + 0.025f * sin(t * 0.9 + p.phase).toFloat()
            val alpha = (70 + 135 * (0.5f + 0.5f * sin(t * 1.6 + p.phase).toFloat())).toInt().coerceIn(30, 220)
            particlePaint.color = Color.argb(alpha, 56, 232, 255)
            canvas.drawCircle(px * w, py * h, p.r * d * 0.6f, particlePaint)
        }

        postInvalidateDelayed(33L)
    }

    private fun drawOrb(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        orbPaint.shader = RadialGradient(cx, cy, radius, color, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, orbPaint)
    }
}
