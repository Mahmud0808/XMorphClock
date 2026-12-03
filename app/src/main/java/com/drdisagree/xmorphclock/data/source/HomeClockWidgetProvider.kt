package com.drdisagree.xmorphclock.data.source

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.drdisagree.xmorphclock.R

class HomeClockWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_home_clock)
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}
