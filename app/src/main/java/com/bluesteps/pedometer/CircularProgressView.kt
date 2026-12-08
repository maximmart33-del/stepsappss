package com.bluesteps.pedometer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class CircularProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var displayedSteps = 0f
    private var animator: ValueAnimator? = null

    var steps: Int = 0
        set(value) {
            val prev = displayedSteps
            field = value
            animator?.cancel()
            animator = ValueAnimator.ofFloat(prev, value.toFloat()).apply {
                duration = if (abs(value - prev) <= 5f) 180L else 480L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    displayedSteps = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

    fun setStepsImmediate(value: Int) {
        animator?.cancel()
        steps = value
        animator?.cancel()
        displayedSteps = value.toFloat()
        invalidate()
    }

    var goal: Int = 10000
        set(value) {
            field = value.coerceAtLeast(1)
            invalidate()
        }

    private val rect = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#182B47")
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val bigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return

        val stroke = size * 0.072f
        val pad = stroke * 1.3f
        val left = (width - size) / 2f + pad
        val top = (height - size) / 2f + pad
        val right = left + size - pad * 2f
        val bottom = top + size - pad * 2f
        rect.set(left, top, right, bottom)

        trackPaint.strokeWidth = stroke
        glowPaint.strokeWidth = stroke * 1.65f
        arcPaint.strokeWidth = stroke

        canvas.drawArc(rect, 0f, 360f, false, trackPaint)

        val ratio = (displayedSteps / goal.toFloat()).coerceIn(0f, 1f)
        val met = displayedSteps >= goal
        val sweep = 360f * ratio

        if (sweep > 0.5f) {
            glowPaint.color = if (met) Color.argb(62, 52, 211, 153) else Color.argb(68, 0, 210, 255)
            arcPaint.shader = if (met) {
                LinearGradient(left, top, right, bottom, Color.parseColor("#10B981"), Color.parseColor("#38E8FF"), Shader.TileMode.CLAMP)
            } else {
                LinearGradient(left, top, right, bottom, intArrayOf(Color.parseColor("#0077FF"), Color.parseColor("#00D2FF"), Color.parseColor("#38E8FF")), null, Shader.TileMode.CLAMP)
            }
            canvas.drawArc(rect, -90f, sweep, false, glowPaint)
            canvas.drawArc(rect, -90f, sweep, false, arcPaint)

            val rad = Math.toRadians((-90f + sweep).toDouble())
            val cx = rect.centerX() + (rect.width() / 2f) * cos(rad).toFloat()
            val cy = rect.centerY() + (rect.height() / 2f) * sin(rad).toFloat()
            canvas.drawCircle(cx, cy, stroke * 0.28f, tipPaint)
        }

        val cx = width / 2f
        val cy = height / 2f
        val pct = ((displayedSteps / goal.toFloat()) * 100f).roundToInt()

        pctPaint.textSize = size * 0.058f
        pctPaint.color = if (met) Color.parseColor("#34D399") else Color.parseColor("#38E8FF")
        canvas.drawText(if (met) "✓ Цель выполнена" else "$pct% от цели", cx, cy - size * 0.13f, pctPaint)

        bigPaint.textSize = size * 0.19f
        canvas.drawText(StepUtils.formatNum(displayedSteps.roundToInt()), cx, cy + size * 0.07f, bigPaint)

        subPaint.textSize = size * 0.058f
        canvas.drawText("из ${StepUtils.formatNum(goal)} шагов", cx, cy + size * 0.18f, subPaint)
    }
}
