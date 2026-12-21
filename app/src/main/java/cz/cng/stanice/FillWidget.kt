package cz.cng.stanice

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import cz.cng.stanice.data.AppData
import cz.cng.stanice.data.Repo
import cz.cng.stanice.data.compute

/** Home screen widget: one tap starts a refuelling, or ends the running one. */
class FillWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = views(context, Repo.get(context).data.value)
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    companion object {
        const val ACTION_FILL = "cz.cng.stanice.FILL"

        fun refresh(context: Context, data: AppData) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, FillWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context, data))
        }

        fun views(context: Context, data: AppData): RemoteViews {
            val running = data.runningSessions.firstOrNull()
            val last = data.finished.firstOrNull()
            val info = when {
                running != null -> "${data.person(running.personId)} plní od ${running.startedAt.time()}"
                last != null -> "Naposledy ${data.person(last.personId)}" + (data.compute(last)?.let { ", ${it.kg.fmt(1)} kg" } ?: "")
                else -> "Zatím žádné tankování"
            }
            val intent = Intent(context, MainActivity::class.java).setAction(ACTION_FILL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val tap = PendingIntent.getActivity(context, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return RemoteViews(context.packageName, R.layout.fill_widget).apply {
                setTextViewText(R.id.widget_title, if (running != null) "Ukončit plnění" else "Začít plnění")
                setTextViewText(R.id.widget_info, info)
                setOnClickPendingIntent(R.id.widget_root, tap)
            }
        }
    }
}
