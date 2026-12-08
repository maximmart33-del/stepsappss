package com.bluesteps.pedometer

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlin.math.roundToInt

class StepWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) updateWidget(context, appWidgetManager, id)
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val comp = ComponentName(context, StepWidgetProvider::class.java)
            for (id in mgr.getAppWidgetIds(comp)) updateWidget(context, mgr, id)
        }

        private fun updateWidget(context: Context, mgr: AppWidgetManager, widgetId: Int) {
            val prefs = PrefsManager(context)
            val db = StepDatabaseHelper(context)
            val steps = db.getStepsForDate(StepUtils.todayKey())
            val goal = prefs.dailyGoal
            val pct = ((steps.toFloat() / goal.toFloat()) * 100f).roundToInt().coerceIn(0, 100)

            val views = RemoteViews(context.packageName, R.layout.widget_steps).apply {
                setTextViewText(R.id.widget_steps, StepUtils.formatNum(steps))
                setTextViewText(R.id.widget_goal, "/ ${StepUtils.formatNum(goal)} шагов")
                setProgressBar(R.id.widget_progress, 100, pct, false)
            }

            val pi = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(widgetId, views)
        }
    }
}
