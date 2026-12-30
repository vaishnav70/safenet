package com.vaishnav.safenet.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.vaishnav.safenet.R
import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.domain.IncidentLevel
import com.vaishnav.safenet.domain.SosCoordinatorLogic

/** Home-screen SOS widget: one tap through the same takeover/dispatch
 *  coordinator. Honest failure text on the widget if start fails. */
class SosWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) updateWidget(ctx, mgr, id, "Tap for help")
    }

    private fun updateWidget(ctx: Context, mgr: AppWidgetManager, id: Int, line: String) {
        val views = RemoteViews(ctx.packageName, R.layout.sos_widget)
        val intent = Intent(ctx, SosWidgetProvider::class.java).apply {
            action = ACTION_WIDGET_SOS
        }
        val pi = PendingIntent.getBroadcast(
            ctx, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.sos_widget_button, pi)
        views.setTextViewText(R.id.sos_widget_status, line)
        mgr.updateAppWidget(id, views)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action == ACTION_WIDGET_SOS) {
            val ok = JourneyService.startSos(
                ctx, "home_widget", IncidentLevel.L3,
                "Help requested from home-screen widget. Iris is taking over.")
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(
                ComponentName(ctx, SosWidgetProvider::class.java))
            if (ok) {
                ids.forEach { updateWidget(ctx, mgr, it, "SOS started") }
            } else {
                runCatching {
                    (ctx.applicationContext as SafeNetApp).localStore
                        .lastAutoTrigger = SosCoordinatorLogic.widgetFailureLine()
                }
                ids.forEach {
                    updateWidget(ctx, mgr, it, "Failed - open SafeNet / call 112")
                }
            }
        }
    }

    companion object { const val ACTION_WIDGET_SOS =
        "com.vaishnav.safenet.action.WIDGET_SOS" }
}
