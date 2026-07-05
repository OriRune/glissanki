package com.glissanki.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.glissanki.GlissankiApplication

/**
 * Home-screen widget (M39, Step 5b — real data).
 *
 * [provideGlance] runs once per Glance-driven update (not a long-lived collector), so it does a
 * one-shot [loadWidgetData] read via [GlissankiApplication.container] — the same
 * `applicationContext as GlissankiApplication` pattern [com.glissanki.work.DailyReminderWorker]
 * uses to reach the manual DI container from non-Compose Android framework code. Tap-through
 * (Step 5c) is not wired yet.
 */
class GlissankiWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as GlissankiApplication
        val data = loadWidgetData(app.container)
        provideContent {
            GlissankiWidgetContent(data)
        }
    }
}

@Composable
private fun GlissankiWidgetContent(data: WidgetData) {
    Column(modifier = GlanceModifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = "Glissanki",
            style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp),
        )
        Text(text = "🔥 ${data.streak} day streak")
        if (data.queueSummary.isEmpty()) {
            Text(text = "Nothing scheduled today")
        } else {
            data.queueSummary.forEach { line ->
                Text(text = line)
            }
        }
    }
}
