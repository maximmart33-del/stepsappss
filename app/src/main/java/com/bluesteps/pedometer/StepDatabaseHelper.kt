package com.bluesteps.pedometer

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

data class DayRecord(val date: String, val steps: Int)

data class StreakInfo(
    val currentStreak: Int,
    val bestStreak: Int,
    val totalGoalsMet: Int
)

data class AllTimeMinMax(
    val totalSteps: Long,
    val maxDay: DayRecord?,
    val minDay: DayRecord?
)

class StepDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, "bluesteps_v2.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE daily_steps (
                date TEXT PRIMARY KEY,
                steps INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    @Synchronized
    fun getStepsForDate(dateKey: String): Int {
        readableDatabase.rawQuery(
            "SELECT steps FROM daily_steps WHERE date = ?",
            arrayOf(dateKey)
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    @Synchronized
    fun setStepsForDate(dateKey: String, steps: Int) {
        val values = ContentValues().apply {
            put("date", dateKey)
            put("steps", steps.coerceAtLeast(0))
        }
        writableDatabase.insertWithOnConflict(
            "daily_steps", null, values, SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    @Synchronized
    fun addStepsForToday(delta: Int): Int {
        val today = StepUtils.todayKey()
        val updated = getStepsForDate(today) + delta.coerceAtLeast(0)
        setStepsForDate(today, updated)
        return updated
    }

    @Synchronized
    fun getRecordsBetween(startKey: String, endKey: String): Map<String, Int> {
        val map = LinkedHashMap<String, Int>()
        readableDatabase.rawQuery(
            "SELECT date, steps FROM daily_steps WHERE date >= ? AND date <= ?",
            arrayOf(startKey, endKey)
        ).use { c ->
            while (c.moveToNext()) {
                map[c.getString(0)] = c.getInt(1)
            }
        }
        return map
    }

    @Synchronized
    fun getAllRecordsMap(): Map<String, Int> {
        val map = LinkedHashMap<String, Int>()
        readableDatabase.rawQuery(
            "SELECT date, steps FROM daily_steps WHERE steps > 0",
            null
        ).use { c ->
            while (c.moveToNext()) {
                map[c.getString(0)] = c.getInt(1)
            }
        }
        return map
    }

    @Synchronized
    fun mergeRemoteRecords(remote: Map<String, Int>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((dateKey, remoteSteps) in remote) {
                if (remoteSteps <= 0) continue
                val localSteps = getStepsForDate(dateKey)
                if (remoteSteps > localSteps) {
                    val values = ContentValues().apply {
                        put("date", dateKey)
                        put("steps", remoteSteps)
                    }
                    db.insertWithOnConflict(
                        "daily_steps", null, values, SQLiteDatabase.CONFLICT_REPLACE
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun clearAllRecords() {
        writableDatabase.delete("daily_steps", null, null)
    }

    @Synchronized
    fun getAllRecordsDesc(): List<DayRecord> {
        val list = ArrayList<DayRecord>()
        readableDatabase.rawQuery(
            "SELECT date, steps FROM daily_steps WHERE steps > 0 ORDER BY date DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(DayRecord(c.getString(0), c.getInt(1)))
            }
        }
        return list
    }

    @Synchronized
    fun calculateStreaks(goal: Int): StreakInfo {
        val safeGoal = goal.coerceAtLeast(1)
        val reachedDates = HashSet<LocalDate>()
        var totalMet = 0
        for (rec in getAllRecordsDesc()) {
            if (rec.steps >= safeGoal) {
                totalMet++
                runCatching { reachedDates.add(StepUtils.keyToDate(rec.date)) }
            }
        }
        val today = LocalDate.now()
        var current = 0
        var cursor = if (reachedDates.contains(today)) today else today.minusDays(1)
        while (reachedDates.contains(cursor)) {
            current++
            cursor = cursor.minusDays(1)
        }
        var best = 0
        var run = 0
        var prev: LocalDate? = null
        for (d in reachedDates.sorted()) {
            run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
            if (run > best) best = run
            prev = d
        }
        return StreakInfo(current, best, totalMet)
    }

    @Synchronized
    fun getAllTimeMinMax(): AllTimeMinMax {
        var total = 0L
        var maxRec: DayRecord? = null
        var minRec: DayRecord? = null
        for (rec in getAllRecordsDesc()) {
            total += rec.steps
            if (maxRec == null || rec.steps > maxRec.steps) maxRec = rec
            if (minRec == null || rec.steps < minRec.steps) minRec = rec
        }
        return AllTimeMinMax(total, maxRec, minRec)
    }
}
