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

/**
 * Home-screen widget (M39, Step 5a — minimal skeleton).
 *
 * This step only proves the Glance pipeline (dependency, manifest registration, receiver, widget
 * class) builds and can be placed on a home screen. It renders static placeholder content — no
 * repository data (Step 5b) and no tap-through (Step 5c) yet.
 */
class GlissankiWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            GlissankiWidgetContent()
        }
    }
}

@Composable
private fun GlissankiWidgetContent() {
    Column(modifier = GlanceModifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = "Glissanki",
            style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp),
        )
        Text(text = "Today's practice")
    }
}
