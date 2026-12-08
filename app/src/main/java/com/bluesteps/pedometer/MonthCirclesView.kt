package com.bluesteps.pedometer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ceil

class MonthCirclesView(context: Context) : View(context) {
    private var yearMonth: YearMonth = YearMonth.now()
    private var map: Map<String, Int> = emptyMap()
    private var goal: Int = 10000
    var onDayClick: ((LocalDate) -> Unit)? = null

    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val circleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dayNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2A3B54") }
    private val rect = RectF()

    private var startOffset = 0
    private var rowCount = 6

    fun setData(ym: YearMonth, records: Map<String, Int>, dailyGoal: Int) {
        yearMonth = ym
        map = records
        goal = dailyGoal.coerceAtLeast(100)
        startOffset = ym.atDay(1).dayOfWeek.value - 1
        rowCount = ceil((startOffset + ym.lengthOfMonth()) / 7.0).toInt()
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val d = resources.displayMetrics.density
        val cell = w / 7f
        val h = (26f * d + rowCount * cell + 8f * d).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0) return

        val d = resources.displayMetrics.density
        headerPaint.textSize = 12f * d
        dayNumPaint.textSize = 13f * d
        arcPaint.strokeWidth = 3f * d

        val cell = width / 7f
        val topHeader = 26f * d
        val radius = cell * 0.39f
        val today = LocalDate.now()

        for (i in 0 until 7) {
            canvas.drawText(StepUtils.daysOne[i], cell * i + cell / 2f, 16f * d, headerPaint)
        }

        val totalCells = rowCount * 7
        val daysInMonth = yearMonth.lengthOfMonth()

        for (idx in 0 until totalCells) {
            val col = idx % 7
            val row = idx / 7
            val cx = col * cell + cell / 2f
            val cy = topHeader + row * cell + cell / 2f
            val dayNum = idx - startOffset + 1

            if (dayNum < 1 || dayNum > daysInMonth) {
                canvas.drawCircle(cx, cy, 2.5f * d, dotPaint)
                continue
            }

            val date = yearMonth.atDay(dayNum)
            val steps = map[StepUtils.dateToKey(date)] ?: 0
            val ratio = (steps.toFloat() / goal.toFloat()).coerceIn(0f, 1f)
            val met = steps >= goal
            val isToday = date == today

            circleFillPaint.color = when {
                met -> Color.parseColor("#1D3B38")
                isToday -> Color.parseColor("#152B47")
                else -> Color.parseColor("#162336")
            }
            canvas.drawCircle(cx, cy, radius, circleFillPaint)

            if (ratio > 0f || isToday) {
                rect.set(cx - radius, cy - radius, cx + radius, cy + radius)
                arcPaint.color = when {
                    met -> Color.parseColor("#34D399")
                    ratio > 0f -> Color.parseColor("#00D2FF")
                    else -> Color.parseColor("#6638E8FF")
                }
                val sweep = if (ratio > 0f) 360f * ratio else 360f
                canvas.drawArc(rect, -90f, sweep, false, arcPaint)
            }

            dayNumPaint.color = when {
                met -> Color.parseColor("#34D399")
                isToday -> Color.parseColor("#38E8FF")
                steps > 0 -> Color.WHITE
                else -> Color.parseColor("#94A3B8")
            }
            val textY = cy - (dayNumPaint.descent() + dayNumPaint.ascent()) / 2f
            canvas.drawText(dayNum.toString(), cx, textY, dayNumPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP && width > 0) {
            val d = resources.displayMetrics.density
            val cell = width / 7f
            val topHeader = 26f * d
            if (event.y >= topHeader) {
                val col = (event.x / cell).toInt().coerceIn(0, 6)
                val row = ((event.y - topHeader) / cell).toInt().coerceIn(0, rowCount - 1)
                val dayNum = row * 7 + col - startOffset + 1
                if (dayNum in 1..yearMonth.lengthOfMonth()) {
                    val chosen = yearMonth.atDay(dayNum)
                    if (!chosen.isAfter(LocalDate.now())) {
                        onDayClick?.invoke(chosen)
                    }
                }
            }
            return true
        }
        return true
    }
}
