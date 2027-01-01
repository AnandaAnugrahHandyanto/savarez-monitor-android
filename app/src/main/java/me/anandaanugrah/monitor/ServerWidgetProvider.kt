package me.anandaanugrah.monitor

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ServerWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val prefs = context.getSharedPreferences("savarez_monitor", Context.MODE_PRIVATE)
        val lanIp = prefs.getString("lan_ip", "192.168.1.5") ?: "192.168.1.5"
        val tsIp = prefs.getString("ts_ip", "100.120.215.46") ?: "100.120.215.46"

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val resolved = resolveHost(lanIp, tsIp)
                val views = RemoteViews(context.packageName, R.layout.widget_savarez)

                val openAppIntent = Intent(context, MainActivity::class.java)
                val openPending = PendingIntent.getActivity(
                    context,
                    0,
                    openAppIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, openPending)

                if (resolved == null) {
                    views.setTextViewText(R.id.widget_status, "OFFLINE")
                    views.setTextViewText(R.id.widget_cpu, "CPU --%")
                    views.setTextViewText(R.id.widget_ram, "RAM --%")
                    views.setTextViewText(R.id.widget_temp, "--°C")
                } else {
                    val m = fetchMetricsOnly(resolved.first, resolved.second, "savarez-server", "Ubuntu", ServerMetrics())
                    views.setTextViewText(R.id.widget_status, resolved.second.uppercase())
                    views.setTextViewText(R.id.widget_cpu, "CPU ${"%.0f".format(m.cpuPercent)}%")
                    views.setTextViewText(R.id.widget_ram, "RAM ${"%.0f".format(m.ramPercent)}%")
                    views.setTextViewText(R.id.widget_temp, m.cpuTempC?.let { "${"%.0f".format(it)}°C" } ?: "--°C")
                }

                appWidgetIds.forEach { id ->
                    appWidgetManager.updateAppWidget(id, views)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
