package com.vaishnav.safenet.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.R

/** Home-screen SOS widget: one tap starts Iris takeover. */
class SosWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) {
            val views = RemoteViews(ctx.packageName, R.layout.sos_widget)
            val intent = Intent(ctx, SosWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_SOS
            }
            val pi = PendingIntent.getBroadcast(
                ctx, id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.sos_widget_button, pi)
            mgr.updateAppWidget(id, views)
        }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action == ACTION_WIDGET_SOS) {
            val svc = Intent(ctx, JourneyService::class.java).apply {
                action = JourneyService.ACTION_FALL_HELP
                putExtra(JourneyService.EXTRA_TRIGGER, "home_widget")
            }
            try { ContextCompat.startForegroundService(ctx, svc) }
            catch (e: Exception) { /* duplicate guard in service */ }
        }
    }

    companion object { const val ACTION_WIDGET_SOS =
        "com.vaishnav.safenet.action.WIDGET_SOS" }
}
