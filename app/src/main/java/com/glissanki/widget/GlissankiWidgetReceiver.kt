package com.glissanki.widget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Entry point the AppWidgetManager/system talks to. Delegates all rendering to [GlissankiWidget]
 * (M39, Step 5a).
 */
class GlissankiWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GlissankiWidget()
}
