package com.pulse.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.session.MediaController
import kotlinx.coroutines.delay
import kotlin.concurrent.thread
import kotlin.math.*
import java.util.Random

@Composable
fun ImmersiveSettingsDialog(store: AppStateStore, onDismiss: () -> Unit) {
    var cyber by remember { mutableStateOf(store.cyberHudEnabled) }
    var holo by remember { mutableStateOf(store.hologramEnabled) }
    var model by remember { mutableStateOf(store.hologramModel) }
    var haptic by remember { mutableStateOf(store.bassHapticsEnabled) }
    var hapticStrength by remember { mutableIntStateOf(store.bassHapticsStrength) }
    var soundboard by remember { mutableStateOf(store.soundboardEnabled) }
    var liquid by remember { mutableStateOf(store.liquidTransitionsEnabled) }
    var modular by remember { mutableStateOf(store.modularWorkspaceEnabled) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.ArrowBack, "Back") }
                    Column(Modifier.weight(1f)) {
                        Text("Immersive Controls", fontSize = 24.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("Pulse v3.2 visual, haptic and workspace controls", style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider()
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ImmersiveSwitch("Cyber-HUD theme", "Adds animated cockpit-style meters, grid lines and digital playback readouts to Now Playing.", cyber) {
                        cyber = it; store.cyberHudEnabled = it
                    }
                    ImmersiveSwitch("3D hologram visual", "Shows a touch-free rotating hologram-style object that reacts while playback is active.", holo) {
                        holo = it; store.hologramEnabled = it
                    }
                    if (holo) {
                        Text("Hologram model", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Sphere", "Cassette", "Turbine").forEach { name ->
                                FilterChip(
                                    selected = model == name,
                                    onClick = { model = name; store.hologramModel = name },
                                    label = { Text(name) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    ImmersiveSwitch("Bass haptic feedback", "Adds short vibration pulses during active playback. Strength can be adjusted or switched off at any time.", haptic) {
                        haptic = it; store.bassHapticsEnabled = it
                    }
                    if (haptic) {
                        Text("Haptic strength", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1 to "Low", 2 to "Medium", 3 to "High").forEach { (value, label) ->
                                FilterChip(
                                    selected = hapticStrength == value,
                                    onClick = { hapticStrength = value; store.bassHapticsStrength = value },
                                    label = { Text(label) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    ImmersiveSwitch("Soundboard trigger pads", "Enables six locally generated effect pads that can play over your current music without downloading sound packs.", soundboard) {
                        soundboard = it; store.soundboardEnabled = it
                    }
                    ImmersiveSwitch("Liquid / ripple transitions", "Adds a short liquid-ripple sweep when switching major Pulse pages.", liquid) {
                        liquid = it; store.liquidTransitionsEnabled = it
                    }
                    ImmersiveSwitch("Movable modular workspace", "Enables a workspace where playback, visualizer and soundboard tiles can be dragged and resized.", modular) {
                        modular = it; store.modularWorkspaceEnabled = it
                    }
                    Text(
                        "Beat Flash is available as an Inside Lighting and Outside Lighting effect. It flashes the on-screen edge only; Pulse does not strobe the physical camera LED.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun ImmersiveSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text(description, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

@Composable
fun ImmersiveNowPlayingExtras(
    controller: MediaController?,
    store: AppStateStore,
    playing: Boolean,
    positionMs: Long,
    title: String
) {
    var showSoundboard by remember { mutableStateOf(false) }
    var showWorkspace by remember { mutableStateOf(false) }
    if (store.cyberHudEnabled) {
        Spacer(Modifier.height(14.dp))
        CyberHudPanel(playing, positionMs, title)
    }
    if (store.hologramEnabled) {
        Spacer(Modifier.height(14.dp))
        HologramPanel(store.hologramModel, playing)
    }
    if (store.soundboardEnabled || store.modularWorkspaceEnabled) {
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (store.soundboardEnabled) {
                OutlinedButton(onClick = { showSoundboard = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.GridOn, null); Spacer(Modifier.width(6.dp)); Text("Soundboard")
                }
            }
            if (store.modularWorkspaceEnabled) {
                OutlinedButton(onClick = { showWorkspace = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.DashboardCustomize, null); Spacer(Modifier.width(6.dp)); Text("Workspace")
                }
            }
        }
    }
    BassHapticDriver(enabled = store.bassHapticsEnabled, strength = store.bassHapticsStrength, playing = playing, positionMs = positionMs)
    if (showSoundboard) SoundboardDialog(onDismiss = { showSoundboard = false })
    if (showWorkspace) ModularWorkspaceDialog(controller, store, playing, positionMs, onDismiss = { showWorkspace = false })
}

@Composable
private fun CyberHudPanel(playing: Boolean, positionMs: Long, title: String) {
    val transition = rememberInfiniteTransition(label = "hud")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "hudPhase")
    val level = if (playing) .25f + .7f * abs(sin(positionMs / 370.0)).toFloat() else .08f
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Color(0xFF071017), tonalElevation = 3.dp) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("CYBER HUD", color = Color(0xFF7DE8FF), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text(if (playing) "ACTIVE" else "STANDBY", color = if (playing) Color(0xFF7CFFB2) else Color.Gray)
            }
            Spacer(Modifier.height(8.dp))
            Canvas(Modifier.fillMaxWidth().height(112.dp)) {
                val grid = Color(0xFF1A5362).copy(alpha = .55f)
                repeat(8) { i -> drawLine(grid, Offset(size.width * i / 8f, 0f), Offset(size.width * i / 8f, size.height), 1f) }
                repeat(4) { i -> drawLine(grid, Offset(0f, size.height * i / 4f), Offset(size.width, size.height * i / 4f), 1f) }
                val bars = 24
                repeat(bars) { i ->
                    val wave = (.22f + .78f * abs(sin(i * .63 + phase * 8.0))).toFloat() * level
                    val x = size.width * (i + .5f) / bars
                    drawLine(Color(0xFF72E8FF), Offset(x, size.height), Offset(x, size.height * (1f - wave)), 5f)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("PEAK ${(level * 100).roundToInt()}%", color = Color(0xFF7DE8FF), fontSize = 12.sp)
                Text("${positionMs / 1000}s", color = Color(0xFF7DE8FF), fontSize = 12.sp)
            }
            Text(title, maxLines = 1, color = Color.White, fontSize = 13.sp)
        }
    }
}

@Composable
private fun HologramPanel(model: String, playing: Boolean) {
    val transition = rememberInfiniteTransition(label = "holo")
    val rotation by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(if (playing) 4200 else 9000, easing = LinearEasing)), label = "holoRot")
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Color(0xFF061019)) {
        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("HOLOGRAM • $model", color = Color(0xFF83E9FF), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Canvas(Modifier.fillMaxWidth().height(180.dp)) {
                val cx = size.width / 2f; val cy = size.height / 2f
                val c = Color(0xFF66E7FF)
                val pulse = if (playing) .85f + .15f * sin(rotation * PI / 90.0).toFloat() else .9f
                when (model) {
                    "Cassette" -> {
                        val w = size.width * .55f * pulse; val h = size.height * .48f
                        drawRoundRect(c.copy(alpha=.18f), Offset(cx-w/2, cy-h/2), androidx.compose.ui.geometry.Size(w,h), androidx.compose.ui.geometry.CornerRadius(22f), style = Stroke(4f))
                        val shift = sin(Math.toRadians(rotation.toDouble())).toFloat() * 22f
                        drawCircle(c, h*.18f, Offset(cx-w*.2f+shift,cy), style=Stroke(4f))
                        drawCircle(c, h*.18f, Offset(cx+w*.2f+shift,cy), style=Stroke(4f))
                        drawLine(c, Offset(cx-w*.24f,cy+h*.3f), Offset(cx+w*.24f,cy+h*.3f), 4f)
                    }
                    "Turbine" -> {
                        repeat(10) { i ->
                            val a = Math.toRadians((rotation + i*36f).toDouble())
                            val r1 = size.minDimension*.08f; val r2 = size.minDimension*.34f*pulse
                            drawLine(c.copy(alpha=.7f), Offset(cx+cos(a).toFloat()*r1, cy+sin(a).toFloat()*r1), Offset(cx+cos(a+.35).toFloat()*r2, cy+sin(a+.35).toFloat()*r2), 4f)
                        }
                        drawCircle(c, size.minDimension*.34f*pulse, Offset(cx,cy), style=Stroke(3f))
                    }
                    else -> {
                        val r = size.minDimension*.31f*pulse
                        drawCircle(c.copy(alpha=.85f), r, Offset(cx,cy), style=Stroke(4f))
                        repeat(5) { i ->
                            val squish = .18f + i*.13f
                            drawOval(c.copy(alpha=.52f), topLeft=Offset(cx-r,cy-r*squish), size=androidx.compose.ui.geometry.Size(r*2,r*squish*2), style=Stroke(2.5f))
                        }
                        val x = cx + cos(Math.toRadians(rotation.toDouble())).toFloat()*r
                        val y = cy + sin(Math.toRadians(rotation.toDouble())).toFloat()*r*.45f
                        drawCircle(Color.White, 6f, Offset(x,y))
                    }
                }
            }
        }
    }
}

@Composable
private fun BassHapticDriver(enabled: Boolean, strength: Int, playing: Boolean, positionMs: Long) {
    val context = LocalContext.current
    LaunchedEffect(enabled, strength, playing) {
        if (!enabled || !playing) return@LaunchedEffect
        val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        while (true) {
            val amp = when (strength) { 1 -> 45; 2 -> 100; else -> 170 }
            if (vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createOneShot(28L + strength*8L, amp))
                else { @Suppress("DEPRECATION") vibrator.vibrate(35L) }
            }
            delay(460L + ((positionMs / 1000L) % 3L) * 35L)
        }
    }
}

@Composable
private fun SoundboardDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onDismiss) { Icon(Icons.Default.ArrowBack, "Back") }
                    Column { Text("Pulse Soundboard", fontSize = 24.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold); Text("Generated locally • plays over the track", style = MaterialTheme.typography.bodySmall) }
                }
                Spacer(Modifier.height(18.dp))
                val pads = listOf(
                    "Air Hit" to SoundFx.AIR_HIT,
                    "Vinyl Zap" to SoundFx.VINYL_ZAP,
                    "Sub Drop" to SoundFx.SUB_DROP,
                    "Sweep Up" to SoundFx.SWEEP_UP,
                    "Noise Wash" to SoundFx.NOISE_WASH,
                    "Pulse Hit" to SoundFx.PULSE_HIT
                )
                pads.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { (label, fx) ->
                            Button(onClick = { SoundboardEngine.play(fx) }, modifier = Modifier.weight(1f).height(92.dp), shape = RoundedCornerShape(22.dp)) { Text(label) }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("These pads use short synthesized sounds generated inside Pulse; no external sound pack is required.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private enum class SoundFx { AIR_HIT, VINYL_ZAP, SUB_DROP, SWEEP_UP, NOISE_WASH, PULSE_HIT }

private object SoundboardEngine {
    private const val sampleRate = 22050
    fun play(fx: SoundFx) = thread(name = "PulseSoundFx", isDaemon = true) {
        runCatching {
            val duration = when (fx) { SoundFx.SUB_DROP, SoundFx.SWEEP_UP, SoundFx.NOISE_WASH -> 650; else -> 320 }
            val n = sampleRate * duration / 1000
            val data = ShortArray(n)
            val rng = Random()
            for (i in 0 until n) {
                val t = i.toDouble() / sampleRate
                val env = (1.0 - i.toDouble() / n).coerceIn(0.0, 1.0)
                val sample = when (fx) {
                    SoundFx.AIR_HIT -> sin(2*PI*(520.0 + 120*sin(t*20))*t) * env + (rng.nextDouble()*2-1)*.15*env
                    SoundFx.VINYL_ZAP -> sin(2*PI*(1200.0 - 900.0*i/n)*t) * env
                    SoundFx.SUB_DROP -> sin(2*PI*(120.0 - 75.0*i/n)*t) * env
                    SoundFx.SWEEP_UP -> sin(2*PI*(180.0 + 1500.0*i/n)*t) * env*.75
                    SoundFx.NOISE_WASH -> (rng.nextDouble()*2-1) * env*.7
                    SoundFx.PULSE_HIT -> (sin(2*PI*190*t) + .5*sin(2*PI*380*t)) * env
                }
                data[i] = (sample.coerceIn(-1.0,1.0) * Short.MAX_VALUE * .42).toInt().toShort()
            }
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            val track = AudioTrack(attrs, format, data.size*2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE)
            track.write(data,0,data.size); track.play(); Thread.sleep(duration.toLong()+80); track.release()
        }
    }
}

@Composable
fun ModularWorkspaceDialog(controller: MediaController?, store: AppStateStore, playing: Boolean, positionMs: Long, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF05090D)) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth().padding(10.dp).align(Alignment.TopCenter)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onDismiss) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
                        Column(Modifier.weight(1f)) { Text("Modular Workspace", color=Color.White, fontSize=22.sp, fontWeight=androidx.compose.ui.text.font.FontWeight.Bold); Text("Drag tiles • use − / + to resize", color=Color.Gray, fontSize=12.sp) }
                        TextButton(onClick = {
                            listOf("playback","visual","pads").forEach { store.saveModuleLayout(it,0f,0f,1f) }
                        }) { Text("Reset") }
                    }
                }
                DraggableModule("playback", store, Modifier.align(Alignment.Center), title = "PLAYBACK") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ controller?.seekBack() }) { Icon(Icons.Default.Replay10, null, tint=Color.White) }
                        FloatingActionButton({ if (playing) controller?.pause() else controller?.play() }, containerColor=Color(0xFF6DE6FF)) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null) }
                        IconButton({ controller?.seekForward() }) { Icon(Icons.Default.Forward10, null, tint=Color.White) }
                    }
                    Text("${positionMs/1000}s", color=Color(0xFF7DE8FF), fontSize=12.sp)
                }
                DraggableModule("visual", store, Modifier.align(Alignment.CenterStart), title = "HUD") {
                    CyberHudPanel(playing, positionMs, "Workspace")
                }
                DraggableModule("pads", store, Modifier.align(Alignment.CenterEnd), title = "PADS") {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button({ SoundboardEngine.play(SoundFx.SUB_DROP) }) { Text("SUB") }
                        Button({ SoundboardEngine.play(SoundFx.SWEEP_UP) }) { Text("SWEEP") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DraggableModule(id: String, store: AppStateStore, modifier: Modifier, title: String, content: @Composable ColumnScope.() -> Unit) {
    var x by remember { mutableFloatStateOf(store.moduleX(id)) }
    var y by remember { mutableFloatStateOf(store.moduleY(id)) }
    var scale by remember { mutableFloatStateOf(store.moduleScale(id)) }
    Surface(
        modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .widthIn(min = 150.dp, max = 270.dp)
            .pointerInput(id) {
                detectDragGestures(
                    onDragEnd = { store.saveModuleLayout(id,x,y,scale) },
                    onDragCancel = { store.saveModuleLayout(id,x,y,scale) }
                ) { change, drag -> change.consume(); x += drag.x; y += drag.y }
            },
        shape = RoundedCornerShape(22.dp),
        color = Color(0xE9142028)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color=Color(0xFF7DE8FF), fontWeight=androidx.compose.ui.text.font.FontWeight.Bold, modifier=Modifier.weight(1f))
                TextButton(onClick = { scale=(scale-.1f).coerceAtLeast(.75f); store.saveModuleLayout(id,x,y,scale) }) { Text("−") }
                TextButton(onClick = { scale=(scale+.1f).coerceAtMost(1.45f); store.saveModuleLayout(id,x,y,scale) }) { Text("+") }
            }
            content()
        }
    }
}

@Composable
fun LiquidRippleTransition(trigger: Any, enabled: Boolean) {
    if (!enabled) return
    val progress = remember { Animatable(1f) }
    LaunchedEffect(trigger) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(520))
    }
    if (progress.value < 1f) {
        Canvas(Modifier.fillMaxSize()) {
            val p = progress.value
            val maxR = hypot(size.width.toDouble(), size.height.toDouble()).toFloat()
            drawCircle(
                color = Color(0xFF77E6FF).copy(alpha = (1f-p)*.16f),
                radius = maxR * p,
                center = Offset(size.width*.5f, size.height*.9f),
                style = Stroke(width = 26f * (1f-p) + 3f)
            )
            drawCircle(
                color = Color(0xFF8A72FF).copy(alpha = (1f-p)*.08f),
                radius = maxR * (p*.78f),
                center = Offset(size.width*.5f, size.height*.9f)
            )
        }
    }
}
