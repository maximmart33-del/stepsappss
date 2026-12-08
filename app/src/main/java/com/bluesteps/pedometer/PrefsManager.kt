package com.bluesteps.pedometer

import android.content.Context
import android.content.SharedPreferences

class PrefsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("bluesteps_prefs", Context.MODE_PRIVATE)

    var dailyGoal: Int
        get() = prefs.getInt("daily_goal", 10000).coerceAtLeast(100)
        set(value) = prefs.edit().putInt("daily_goal", value.coerceAtLeast(100)).apply()

    var goalUpdatedAt: Long
        get() = prefs.getLong("goal_updated_at", 0L)
        set(value) = prefs.edit().putLong("goal_updated_at", value).apply()

    var lockscreenEnabled: Boolean
        get() = prefs.getBoolean("lockscreen_enabled", true)
        set(value) = prefs.edit().putBoolean("lockscreen_enabled", value).apply()

    var lastSensorTotal: Float
        get() = prefs.getFloat("last_sensor_total", -1f)
        set(value) = prefs.edit().putFloat("last_sensor_total", value).apply()

    var lastSensorDate: String
        get() = prefs.getString("last_sensor_date", "") ?: ""
        set(value) = prefs.edit().putString("last_sensor_date", value).apply()

    var userUid: String
        get() = prefs.getString("user_uid", "") ?: ""
        set(value) = prefs.edit().putString("user_uid", value).apply()

    var userEmail: String
        get() = prefs.getString("user_email", "") ?: ""
        set(value) = prefs.edit().putString("user_email", value).apply()

    var userName: String
        get() = prefs.getString("user_name", "") ?: ""
        set(value) = prefs.edit().putString("user_name", value).apply()

    var lastSyncTime: String
        get() = prefs.getString("last_sync_time", "Ещё не синхронизировано") ?: "Ещё не синхронизировано"
        set(value) = prefs.edit().putString("last_sync_time", value).apply()

    fun clearAccount() {
        prefs.edit()
            .remove("user_uid")
            .remove("user_email")
            .remove("user_name")
            .remove("last_sync_time")
            .remove("goal_updated_at")
            .apply()
    }
}
