package com.bluesteps.pedometer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import java.time.LocalDate
import kotlin.math.max

class WeekCapsulesView(context: Context) : View(context) {
    private var days: List<LocalDate> = emptyList()
    private var values: List<Int> = emptyList()
    private var goal: Int = 10000
    var onDayClick: ((LocalDate) -> Unit)? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#132035") }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#94A3B8")
    }
    private val rect = RectF()

    fun setData(weekDays: List<LocalDate>, stepVals: List<Int>, dailyGoal: Int) {
        days = weekDays
        values = stepVals
        goal = dailyGoal.coerceAtLeast(100)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (days.isEmpty() || width == 0 || height == 0) return

        val d = resources.displayMetrics.density
        dayPaint.textSize = 12f * d
        valPaint.textSize = 11f * d
        hintPaint.textSize = 9.5f * d

        val today = LocalDate.now()
        val maxScale = max(goal, (values.maxOrNull() ?: 0)).coerceAtLeast(1000)
        val slotW = width / 7f
        val capW = (slotW * 0.62f).coerceAtMost(36f * d)
        val capTop = 44f * d
        val capBottom = height - 8f * d
        val capH = (capBottom - capTop).coerceAtLeast(10f)
        val radius = capW / 2f
        val goalLabel = if (goal >= 1000) "${goal / 1000} тыс." else "$goal"

        for (i in 0 until 7) {
            val day = days[i]
            val steps = values.getOrElse(i) { 0 }
            val cx = slotW * i + slotW / 2f
            val isToday = day == today
            val met = steps >= goal

            dayPaint.color = if (isToday) Color.parseColor("#38E8FF") else Color.parseColor("#94A3B8")
            canvas.drawText(StepUtils.daysOne[i], cx, 15f * d, dayPaint)

            valPaint.color = when {
                met -> Color.parseColor("#34D399")
                isToday -> Color.WHITE
                steps > 0 -> Color.parseColor("#CBD5E1")
                else -> Color.parseColor("#64748B")
            }
            canvas.drawText(StepUtils.formatCompact(steps), cx, 33f * d, valPaint)

            rect.set(cx - capW / 2f, capTop, cx + capW / 2f, capBottom)
            canvas.drawRoundRect(rect, radius, radius, trackPaint)
            strokePaint.color = if (isToday) Color.parseColor("#8800D2FF") else Color.parseColor("#441E324D")
            canvas.drawRoundRect(rect, radius, radius, strokePaint)

            if (steps > 0) {
                val ratio = (steps.toFloat() / maxScale.toFloat()).coerceIn(0f, 1f)
                val fillH = max(capW * 0.9f, capH * ratio).coerceAtMost(capH)
                val fTop = capBottom - fillH
                rect.set(cx - capW / 2f, fTop, cx + capW / 2f, capBottom)
                fillPaint.shader = if (met) {
                    LinearGradient(cx, fTop, cx, capBottom, Color.parseColor("#34D399"), Color.parseColor("#059669"), Shader.TileMode.CLAMP)
                } else {
                    LinearGradient(cx, fTop, cx, capBottom, Color.parseColor("#38E8FF"), Color.parseColor("#0077FF"), Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(rect, radius, radius, fillPaint)
            }

            if (i == 0) {
                canvas.drawText(goalLabel, cx, capTop + 18f * d, hintPaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP && days.size == 7 && width > 0) {
            val idx = ((event.x / width) * 7f).toInt().coerceIn(0, 6)
            val chosen = days[idx]
            if (!chosen.isAfter(LocalDate.now())) {
                onDayClick?.invoke(chosen)
            }
            return true
        }
        return true
    }
}
