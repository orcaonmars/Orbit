package com.hydrogen.ai

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import android.text.Layout
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.hydrogen.ai.model.QuickAction

/**
 * "Ask Pagoda" home-screen widget: a search-bar style pill. Tapping the bar opens a fresh chat with the
 * keyboard up; the camera and mic buttons hand off exactly like the launcher shortcuts. The widget holds
 * no data and never sends anything by itself.
 */
class AskWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id ->
            update(context, manager, id, manager.getAppWidgetOptions(id))
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle
    ) {
        update(context, manager, appWidgetId, newOptions)
    }

    private fun update(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val showHint = hintFits(context, widthDp)
        val views = RemoteViews(context.packageName, R.layout.widget_ask).apply {
            setViewVisibility(R.id.widget_ask_hint, if (showHint) View.VISIBLE else View.INVISIBLE)
            setOnClickPendingIntent(R.id.widget_ask_bar, launch(context, QuickAction.NEW_CHAT))
            setOnClickPendingIntent(R.id.widget_ask_photo, launch(context, QuickAction.ASK_PHOTO))
            setOnClickPendingIntent(R.id.widget_ask_voice, launch(context, QuickAction.VOICE))
        }
        manager.updateAppWidget(id, views)
    }

    /** Measure the real label at the launcher’s narrowest width. Never shrink the font or touch targets. */
    private fun hintFits(context: Context, widthDp: Int): Boolean {
        if (widthDp <= 0) return false
        val width = (widthDp * context.resources.displayMetrics.density).toInt()
        val row = LayoutInflater.from(context).inflate(R.layout.widget_ask, FrameLayout(context), false)
        row.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val hint = row.findViewById<TextView>(R.id.widget_ask_hint)
        val metrics = hint.paint.fontMetricsInt
        return Layout.getDesiredWidth(hint.text, hint.paint) <= hint.measuredWidth &&
            metrics.bottom - metrics.top <= hint.measuredHeight
    }

    private fun launch(context: Context, action: QuickAction): PendingIntent {
        val intent = QuickActionIntents.entry(context, action)
        return PendingIntent.getActivity(
            context,
            action.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
