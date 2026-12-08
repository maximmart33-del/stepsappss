package com.bluesteps.pedometer

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

object StepUtils {
    private val dbFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    private val numFmt = DecimalFormat("#,###").apply {
        decimalFormatSymbols = DecimalFormatSymbols(Locale("ru", "RU")).apply {
            groupingSeparator = ' '
        }
    }

    val monthsNom = arrayOf(
        "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
        "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"
    )
    private val monthsGen = arrayOf(
        "янв", "фев", "мар", "апр", "мая", "июн",
        "июл", "авг", "сен", "окт", "ноя", "дек"
    )
    val daysShort = arrayOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
    val daysOne = arrayOf("П", "В", "С", "Ч", "П", "С", "В")

    fun todayKey(): String = LocalDate.now().format(dbFmt)
    fun dateToKey(date: LocalDate): String = date.format(dbFmt)
    fun keyToDate(key: String): LocalDate = LocalDate.parse(key, dbFmt)
    fun mondayOf(date: LocalDate): LocalDate = date.with(DayOfWeek.MONDAY)

    fun formatNum(value: Int): String = numFmt.format(value)
    fun formatLong(value: Long): String = numFmt.format(value)

    fun formatCompact(value: Int): String {
        return when {
            value <= 0 -> "0"
            value >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000f)
            value >= 10_000 -> "${value / 1000}k"
            value >= 1_000 -> String.format(Locale.US, "%.1fk", value / 1000f).replace(".0k", "k")
            else -> value.toString()
        }
    }

    fun formatDistance(steps: Int): String {
        val meters = (steps * 0.76).roundToInt()
        return if (meters >= 1000) {
            String.format(Locale.US, "%.2f км", meters / 1000.0)
        } else {
            "$meters м"
        }
    }

    fun formatDateHuman(date: LocalDate): String {
        val today = LocalDate.now()
        return when (date) {
            today -> "Сегодня"
            today.minusDays(1) -> "Вчера"
            else -> {
                val dow = daysShort[date.dayOfWeek.value - 1]
                val m = monthsGen[date.monthValue - 1]
                if (date.year == today.year) "$dow, ${date.dayOfMonth} $m"
                else "${date.dayOfMonth} $m ${date.year}"
            }
        }
    }

    fun formatWeekRange(monday: LocalDate): String {
        val sunday = monday.plusDays(6)
        val m1 = monthsGen[monday.monthValue - 1]
        val m2 = monthsGen[sunday.monthValue - 1]
        return if (monday.monthValue == sunday.monthValue) {
            "${monday.dayOfMonth}–${sunday.dayOfMonth} $m2 ${sunday.year}"
        } else {
            "${monday.dayOfMonth} $m1 – ${sunday.dayOfMonth} $m2"
        }
    }
}
