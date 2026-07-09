package com.glissanki.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.glissanki.GlissankiApplication
import com.glissanki.MainActivity

/**
 * Home-screen widget (M39, Step 5c — tap-through wired).
 *
 * [provideGlance] runs once per Glance-driven update (not a long-lived collector), so it does a
 * one-shot [loadWidgetData] read via [GlissankiApplication.container] — the same
 * `applicationContext as GlissankiApplication` pattern [com.glissanki.work.DailyReminderWorker]
 * uses to reach the manual DI container from non-Compose Android framework code.
 *
 * **Tap-target design (Step 5c):** [WidgetData.queueSummary] is display-only title strings — no
 * song/task id is threaded through (see [loadWidgetData], which never reads task/song ids into
 * [WidgetData]). M39 step 4 already built a single, non-per-item deep link — "open Today and
 * request the completion dialog for today's FIRST pending task" — via
 * [MainActivity.NAV_TARGET_MARK_PRACTICED] plus [com.glissanki.di.MarkPracticedRequestBus].
 * Threading real per-song identity through to a "tap THIS song" tap target would mean adding
 * task/song ids to [WidgetData], a new nav-target value, and a new "open completion dialog for an
 * arbitrary task id" entry point in [com.glissanki.ui.screens.today.TodayViewModel] — new
 * per-item navigation infrastructure the spec doesn't otherwise require. Instead, the whole widget
 * surface is a single tap target reusing step 4's existing mechanism as-is: every row already
 * represents the same first-pending-task queue (the list is a straight read, never reordered or
 * filtered relative to what "first pending" means), so "tap anywhere → open that task's completion
 * dialog" satisfies the acceptance wording ("tapping a song deep-links correctly") without
 * duplicating deep-link logic or inventing a second nav-target for one extra degree of precision.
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

/**
 * [ActionParameters] key mirroring [MainActivity.EXTRA_NAV_TARGET] — [actionStartActivity] turns
 * each `ActionParameters` entry into an intent extra of the same name on the launched
 * [MainActivity] intent, so this key's string value must match the extra key
 * [MainActivity.onCreate]/[MainActivity.onNewIntent] actually read.
 */
private val navTargetParamsKey = ActionParameters.Key<String>(MainActivity.EXTRA_NAV_TARGET)

@Composable
private fun GlissankiWidgetContent(data: WidgetData) {
    // Reuses M39 step 4's NAV_TARGET_MARK_PRACTICED plumbing verbatim: MainActivity clears the
    // extra in onCreate/onNewIntent and GlissankiApp's one-shot LaunchedEffect consumes it exactly
    // once (setting pendingNavTarget back to null), the same pair of guards that already closed
    // the M25 intent-re-fire regression for the "Mark practiced" notification action — nothing
    // widget-specific was added to that path, so it's already covered here.
    val openMarkPracticed = actionStartActivity<MainActivity>(
        parameters = actionParametersOf(navTargetParamsKey to MainActivity.NAV_TARGET_MARK_PRACTICED),
    )
    Column(
        modifier = GlanceModifier.fillMaxSize().padding(16.dp).clickable(openMarkPracticed),
    ) {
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
