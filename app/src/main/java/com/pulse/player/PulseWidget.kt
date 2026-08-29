package com.pulse.player

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.Spacer
import androidx.glance.layout.width
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import android.graphics.Color

class PulseWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { WidgetContent() }
    }
}

@Composable
private fun WidgetContent() {
    Column(GlanceModifier.fillMaxSize().padding(12.dp)) {
        Text("＋ Pulse", style = TextStyle(color = ColorProvider(Color.WHITE)))
        Text("▁▂▄▆█▇▅▃▂▅▇▆▄▂▁", style = TextStyle(color = ColorProvider(0xFF80D8FF.toInt())))
        Row(GlanceModifier.fillMaxWidth().padding(top = 6.dp)) {
            Text("♡", GlanceModifier.clickable(actionRunCallback<LikeAction>()))
            Spacer(GlanceModifier.width(18.dp))
            Text("◀", GlanceModifier.clickable(actionRunCallback<PrevAction>()))
            Spacer(GlanceModifier.width(18.dp))
            Text("▶/Ⅱ", GlanceModifier.clickable(actionRunCallback<ToggleAction>()))
            Spacer(GlanceModifier.width(18.dp))
            Text("▶|", GlanceModifier.clickable(actionRunCallback<NextAction>()))
        }
        Row(GlanceModifier.fillMaxWidth().padding(top = 8.dp)) {
            Text("+10m", GlanceModifier.clickable(actionRunCallback<SleepAction>()))
            Spacer(GlanceModifier.width(24.dp))
            Text("Speed", GlanceModifier.clickable(actionRunCallback<SpeedAction>()))
        }
    }
}

private fun send(context: Context, action: String) {
    context.startService(Intent(context, PlaybackService::class.java).setAction(action))
}
class ToggleAction : ActionCallback { override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = send(context, PlaybackService.ACTION_TOGGLE) }
class PrevAction : ActionCallback { override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = send(context, PlaybackService.ACTION_PREVIOUS) }
class NextAction : ActionCallback { override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = send(context, PlaybackService.ACTION_NEXT) }
class SpeedAction : ActionCallback { override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = send(context, PlaybackService.ACTION_SPEED) }
class SleepAction : ActionCallback { override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = send(context, PlaybackService.ACTION_SLEEP_10) }
class LikeAction : ActionCallback { override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = send(context, PlaybackService.ACTION_LIKE) }
