package com.pulse.player

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

class VideoActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VideoApp { finish() } }
    }
}

private enum class VideoPage { HOME, LIBRARY, FAVORITES, FOLDERS, SEARCH, SETTINGS }

@Composable
private fun VideoApp(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? VideoActivity
    val prefs = remember { context.getSharedPreferences("pulse_video_state", Context.MODE_PRIVATE) }
    val appStore = remember { AppStateStore(context) }
    var videos by remember { mutableStateOf(emptyList<VideoItem>()) }
    var selected by remember { mutableStateOf<VideoItem?>(null) }
    var page by remember { mutableStateOf(VideoPage.HOME) }
    var query by remember { mutableStateOf("") }
    var grid by remember { mutableStateOf(prefs.getBoolean("grid", false)) }
    var liked by remember { mutableStateOf(loadIdSet(prefs, "liked")) }
    var recent by remember { mutableStateOf(loadIdList(prefs, "recent")) }
    var refresh by remember { mutableIntStateOf(0) }
    var showTutorial by remember { mutableStateOf(false) }

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
    val scan = { videos = VideoRepository(context).scan() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) scan() }
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) scan() else launcher.launch(permission)
    }

    val background = if (appStore.customBackgroundEnabled) Color(appStore.backgroundColor) else Color.Black
    MaterialTheme(colorScheme = darkColorScheme(background = background, surface = background)) {
        Surface(Modifier.fillMaxSize(), color = background) {
            Box(Modifier.fillMaxSize()) {
                if (selected != null) {
                    VideoPlayerScreen(
                        video = selected!!,
                        allVideos = videos,
                        prefs = prefs,
                        store = appStore,
                        liked = liked.contains(selected!!.id),
                        onLike = {
                            liked = toggleId(liked, selected!!.id)
                            saveIdSet(prefs, "liked", liked)
                        },
                        onVideoChanged = { v ->
                            selected = v
                            recent = (listOf(v.id) + recent.filterNot { it == v.id }).take(30)
                            saveIdList(prefs, "recent", recent)
                        },
                        onClose = { selected = null }
                    )
                } else {
                    Column(Modifier.fillMaxSize()) {
                        VideoTopBar(
                            page = page,
                            grid = grid,
                            onBack = onBack,
                            onGrid = {
                                grid = !grid
                                prefs.edit().putBoolean("grid", grid).apply()
                            },
                            onSearch = { page = VideoPage.SEARCH }
                        )
                        Box(Modifier.weight(1f)) {
                            when (page) {
                                VideoPage.HOME -> VideoHome(
                                    videos = videos,
                                    liked = liked,
                                    recent = recent,
                                    onOpen = { v ->
                                        selected = v
                                        recent = (listOf(v.id) + recent.filterNot { it == v.id }).take(30)
                                        saveIdList(prefs, "recent", recent)
                                    },
                                    onLibrary = { page = VideoPage.LIBRARY },
                                    onFavorites = { page = VideoPage.FAVORITES },
                                    onFolders = { page = VideoPage.FOLDERS }
                                )
                                VideoPage.LIBRARY -> VideoLibrary(videos, grid, liked, onOpen = { v ->
                                    selected = v
                                    recent = (listOf(v.id) + recent.filterNot { it == v.id }).take(30)
                                    saveIdList(prefs, "recent", recent)
                                }, onLike = { id -> liked = toggleId(liked, id); saveIdSet(prefs, "liked", liked) })
                                VideoPage.FAVORITES -> VideoLibrary(videos.filter { liked.contains(it.id) }, grid, liked, onOpen = { selected = it }, onLike = { id -> liked = toggleId(liked, id); saveIdSet(prefs, "liked", liked) })
                                VideoPage.FOLDERS -> VideoFolders(videos, liked, onOpen = { selected = it }, onLike = { id -> liked = toggleId(liked, id); saveIdSet(prefs, "liked", liked) })
                                VideoPage.SEARCH -> VideoSearch(videos, query, { query = it }, liked, onOpen = { selected = it }, onLike = { id -> liked = toggleId(liked, id); saveIdSet(prefs, "liked", liked) })
                                VideoPage.SETTINGS -> VideoSettings(
                                    store = appStore,
                                    grid = grid,
                                    onGrid = { grid = it; prefs.edit().putBoolean("grid", it).apply() },
                                    onRescan = { scan(); refresh++ },
                                    onTutorial = { showTutorial = true },
                                    onMusic = {
                                        context.startActivity(Intent(context, MainActivity::class.java).apply {
                                            putExtra("start_mode", "music")
                                            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                        })
                                    }
                                )
                            }
                        }
                        NavigationBar(containerColor = background) {
                            NavigationBarItem(
                                selected = page == VideoPage.HOME,
                                onClick = { page = VideoPage.HOME },
                                icon = { Icon(Icons.Default.Home, null) },
                                label = { Text("Home") }
                            )
                            NavigationBarItem(
                                selected = page == VideoPage.LIBRARY,
                                onClick = { page = VideoPage.LIBRARY },
                                icon = { Icon(Icons.Default.VideoLibrary, null) },
                                label = { Text("Library") }
                            )
                            NavigationBarItem(
                                selected = page == VideoPage.SEARCH,
                                onClick = { page = VideoPage.SEARCH },
                                icon = { Icon(Icons.Default.Search, null) },
                                label = { Text("Search") }
                            )
                            NavigationBarItem(
                                selected = page == VideoPage.SETTINGS,
                                onClick = { page = VideoPage.SETTINGS },
                                icon = { Icon(Icons.Default.Settings, null) },
                                label = { Text("Settings") }
                            )
                        }
                    }
                }
                if (selected == null) LiquidRippleTransition(trigger = page, enabled = appStore.liquidTransitionsEnabled)
                if (selected == null && appStore.edgeLightingEnabled) VideoEdgeOverlay(appStore)
                if (showTutorial) PulseTutorialScreen(onDone = { showTutorial = false }, allowSkip = true)
            }
        }
    }
}

@Composable
private fun VideoTopBar(page: VideoPage, grid: Boolean, onBack: () -> Unit, onGrid: () -> Unit, onSearch: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") }
        Column(Modifier.weight(1f)) {
            Text("AURIX Video", fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(page.name.lowercase().replaceFirstChar { it.uppercase() }, color = Color.Gray, fontSize = 12.sp)
        }
        if (page == VideoPage.LIBRARY) IconButton(onClick = onGrid) { Icon(if (grid) Icons.Default.ViewList else Icons.Default.GridView, "Change view") }
        IconButton(onClick = onSearch) { Icon(Icons.Default.Search, "Search") }
    }
}

@Composable
private fun VideoHome(videos: List<VideoItem>, liked: Set<Long>, recent: List<Long>, onOpen: (VideoItem) -> Unit, onLibrary: () -> Unit, onFavorites: () -> Unit, onFolders: () -> Unit) {
    val recentVideos = recent.mapNotNull { id -> videos.firstOrNull { it.id == id } }.take(8)
    val likedVideos = videos.filter { liked.contains(it.id) }.take(8)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Your videos", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Local playback with the same Pulse controls", color = Color.Gray)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickVideoCard("All videos", "${videos.size} videos", Icons.Default.VideoLibrary, Modifier.weight(1f), onLibrary)
                QuickVideoCard("Favorites", "${liked.size} liked", Icons.Default.Favorite, Modifier.weight(1f), onFavorites)
            }
        }
        item {
            QuickVideoCard("Folders", "Browse by storage folder", Icons.Default.Folder, Modifier.fillMaxWidth(), onFolders)
        }
        if (recentVideos.isNotEmpty()) {
            item { Text("Recently played", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            items(recentVideos, key = { "recent-${it.id}" }) { VideoRow(it, liked.contains(it.id), onOpen = { onOpen(it) }, onLike = null) }
        }
        if (likedVideos.isNotEmpty()) {
            item { Text("Favorites", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            items(likedVideos, key = { "fav-${it.id}" }) { VideoRow(it, true, onOpen = { onOpen(it) }, onLike = null) }
        }
    }
}

@Composable
private fun QuickVideoCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Surface(modifier.height(110.dp).clickable(onClick = onClick), shape = RoundedCornerShape(22.dp), tonalElevation = 2.dp) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, null)
            Column { Text(title, fontWeight = FontWeight.Bold); Text(subtitle, color = Color.Gray, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun VideoLibrary(videos: List<VideoItem>, grid: Boolean, liked: Set<Long>, onOpen: (VideoItem) -> Unit, onLike: (Long) -> Unit) {
    if (grid) {
        LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            gridItems(videos, key = { it.id }) { v -> VideoGridCard(v, liked.contains(v.id), { onOpen(v) }, { onLike(v.id) }) }
        }
    } else {
        LazyColumn(contentPadding = PaddingValues(vertical = 6.dp)) {
            items(videos, key = { it.id }) { v -> VideoRow(v, liked.contains(v.id), { onOpen(v) }, { onLike(v.id) }) }
        }
    }
}


@Composable
private fun VideoFolders(videos: List<VideoItem>, liked: Set<Long>, onOpen: (VideoItem) -> Unit, onLike: (Long) -> Unit) {
    val groups = remember(videos) { videos.groupBy { it.folder }.toList().sortedBy { it.first.lowercase() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        groups.forEach { (folder, itemsInFolder) ->
            item(key = "folder-$folder") {
                Text(folder, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                Text("${itemsInFolder.size} videos", color = Color.Gray, fontSize = 12.sp)
            }
            items(itemsInFolder, key = { "folder-${folder}-${it.id}" }) { v -> VideoRow(v, liked.contains(v.id), { onOpen(v) }, { onLike(v.id) }) }
        }
    }
}

@Composable
private fun VideoSearch(videos: List<VideoItem>, query: String, onQuery: (String) -> Unit, liked: Set<Long>, onOpen: (VideoItem) -> Unit, onLike: (Long) -> Unit) {
    val results = remember(videos, query) { if (query.isBlank()) videos else videos.filter { it.title.contains(query, true) || it.folder.contains(query, true) } }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        OutlinedTextField(query, onQuery, Modifier.fillMaxWidth(), label = { Text("Search videos or folders") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true)
        Spacer(Modifier.height(8.dp))
        LazyColumn { items(results, key = { it.id }) { v -> VideoRow(v, liked.contains(v.id), { onOpen(v) }, { onLike(v.id) }) } }
    }
}

@Composable
private fun VideoRow(video: VideoItem, liked: Boolean, onOpen: () -> Unit, onLike: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        VideoThumb(video, Modifier.size(width = 92.dp, height = 58.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(video.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text("${formatVideoMs(video.durationMs)} • ${video.folder}", color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onLike != null) IconButton(onClick = onLike) { Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite") }
    }
}

@Composable
private fun VideoGridCard(video: VideoItem, liked: Boolean, onOpen: () -> Unit, onLike: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(onClick = onOpen), shape = RoundedCornerShape(18.dp), tonalElevation = 2.dp) {
        Column {
            Box {
                VideoThumb(video, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                IconButton(onClick = onLike, modifier = Modifier.align(Alignment.TopEnd)) { Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite") }
            }
            Column(Modifier.padding(10.dp)) {
                Text(video.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                Text(formatVideoMs(video.durationMs), color = Color.Gray, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun VideoThumb(video: VideoItem, modifier: Modifier) {
    val context = LocalContext.current
    var bitmap by remember(video.id) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(video.id) {
        bitmap = runCatching {
            if (Build.VERSION.SDK_INT >= 29) context.contentResolver.loadThumbnail(Uri.parse(video.uri), android.util.Size(480, 270), null).asImageBitmap() else null
        }.getOrNull()
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color.DarkGray), contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Icon(Icons.Default.Movie, null, Modifier.size(30.dp), tint = Color.LightGray)
    }
}

@Composable
private fun VideoPlayerScreen(
    video: VideoItem,
    allVideos: List<VideoItem>,
    prefs: android.content.SharedPreferences,
    store: AppStateStore,
    liked: Boolean,
    onLike: () -> Unit,
    onVideoChanged: (VideoItem) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? VideoActivity
    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showEq by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(prefs.getFloat("speed", 1f)) }
    var sleepEnd by remember { mutableLongStateOf(prefs.getLong("sleep_end", 0L)) }
    var repeat by remember { mutableStateOf(prefs.getBoolean("repeat", false)) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    val player = remember(video.id) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(video.uri))
            repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            playbackParameters = PlaybackParameters(speed)
            prepare()
            seekTo(if (prefs.getLong("id", -1) == video.id) prefs.getLong("pos", 0L) else 0L)
        }
    }

    LaunchedEffect(player) {
        delay(500)
        runCatching { AudioEffectEngine.attach(player.audioSessionId, store) }
    }
    LaunchedEffect(sleepEnd, player) {
        while (sleepEnd > System.currentTimeMillis()) {
            val left = sleepEnd - System.currentTimeMillis()
            if (left <= 60_000L) player.volume = (left / 60_000f).coerceIn(0f, 1f) else player.volume = 1f
            delay(1000)
        }
        if (sleepEnd > 0L) {
            player.pause(); player.volume = 1f
            sleepEnd = 0L; prefs.edit().putLong("sleep_end", 0L).apply()
        }
    }

    DisposableEffect(player) {
        onDispose {
            prefs.edit().putLong("id", video.id).putLong("pos", player.currentPosition).putFloat("speed", speed).putBoolean("repeat", repeat).apply()
            player.release()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    WindowCompat.setDecorFitsSystemWindows(activity?.window ?: return@IconButton, true)
                    onClose()
                }) { Icon(Icons.Default.ArrowBack, "Back") }
                Text(video.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                IconButton(onClick = onLike) { Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorite") }
                IconButton(onClick = {
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    activity?.window?.let { w ->
                        WindowCompat.setDecorFitsSystemWindows(w, false)
                        WindowCompat.getInsetsController(w, w.decorView).hide(WindowInsetsCompat.Type.systemBars())
                    }
                }) { Icon(Icons.Default.Fullscreen, "Landscape fullscreen") }
            }

            Box(
                Modifier.fillMaxWidth().weight(1f).background(Color.Black)
                    .pointerInput(Unit) {
                        var total = 0f
                        detectVerticalDragGestures(
                            onVerticalDrag = { change, amount -> total += amount; change.consume() },
                            onDragEnd = {
                                val ratio = (-total / size.height).coerceIn(-1f, 1f)
                                if (ratio != 0f) {
                                    // Left half changes brightness; right half changes media volume.
                                    // The last pointer x is not retained here, so use volume as the safe universal gesture.
                                    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (current + ratio * max).roundToInt().coerceIn(0, max), 0)
                                }
                                total = 0f
                            }
                        )
                    }
            ) {
                AndroidView(
                    factory = { PlayerView(it).apply { this.player = player; useController = true; controllerAutoShow = true } },
                    modifier = Modifier.fillMaxSize(),
                    update = { it.player = player }
                )
                if (store.edgeLightingEnabled) VideoEdgeOverlay(store)
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { player.seekTo((player.currentPosition - 15_000).coerceAtLeast(0)) }) { Icon(Icons.Default.Replay10, "Back 15 seconds") }
                IconButton(onClick = { showSpeed = true }) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Default.Speed, null); Text("${speed}×", fontSize = 10.sp) } }
                IconButton(onClick = { repeat = !repeat; player.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF; prefs.edit().putBoolean("repeat", repeat).apply() }) { Icon(Icons.Default.RepeatOne, "Repeat", tint = if (repeat) MaterialTheme.colorScheme.primary else LocalContentColor.current) }
                IconButton(onClick = { showSleep = true }) { Icon(Icons.Default.Bedtime, "Sleep timer") }
                IconButton(onClick = { showEq = true }) { Icon(Icons.Default.Equalizer, "Equalizer") }
                IconButton(onClick = { player.seekTo((player.currentPosition + 15_000).coerceAtMost(player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE)) }) { Icon(Icons.Default.Forward10, "Forward 15 seconds") }
            }
        }
    }

    if (showSpeed) VideoSpeedDialog(speed, onSet = { s -> speed = s; player.playbackParameters = PlaybackParameters(s); prefs.edit().putFloat("speed", s).apply() }, onDismiss = { showSpeed = false })
    if (showSleep) VideoSleepDialog(sleepEnd, onSet = { end -> sleepEnd = end; prefs.edit().putLong("sleep_end", end).apply() }, onDismiss = { showSleep = false })
    if (showEq) PulseEqualizerDialog(store = store, onDismiss = { showEq = false })
}

@Composable
private fun VideoSpeedDialog(current: Float, onSet: (Float) -> Unit, onDismiss: () -> Unit) {
    var speed by remember(current) { mutableFloatStateOf(current) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Video playback speed") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${"%.2f".format(speed)}×", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Slider(speed, { speed = it; onSet(it) }, valueRange = 0.5f..2f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(.75f, 1f, 1.25f, 1.5f, 2f).forEach { s -> AssistChip(onClick = { speed = s; onSet(s) }, label = { Text("${s}×") }) }
            }
            Text("Media3 keeps normal pitch while changing speed on supported devices.", color = Color.Gray, fontSize = 12.sp)
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}

@Composable
private fun VideoSleepDialog(currentEnd: Long, onSet: (Long) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Video sleep timer") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (currentEnd > System.currentTimeMillis()) "Timer active" else "Choose when video should pause")
            listOf(15, 30, 45, 60, 90).chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { min -> AssistChip(onClick = { onSet(System.currentTimeMillis() + min * 60_000L) }, label = { Text("$min min") }) } }
            }
            OutlinedButton(onClick = { onSet(0L) }, Modifier.fillMaxWidth()) { Text("Cancel timer") }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}

@Composable
private fun VideoSettings(store: AppStateStore, grid: Boolean, onGrid: (Boolean) -> Unit, onRescan: () -> Unit, onTutorial: () -> Unit, onMusic: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("pulse_video_state", Context.MODE_PRIVATE) }
    var showInside by remember { mutableStateOf(false) }
    var showOutside by remember { mutableStateOf(false) }
    var showEq by remember { mutableStateOf(false) }
    var showAppearance by remember { mutableStateOf(false) }
    var showImmersive by remember { mutableStateOf(false) }
    var showPlayback by remember { mutableStateOf(false) }
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { VideoSettingTile(Icons.Default.GridView, "Library view", if (grid) "Grid" else "List") { onGrid(!grid) } }
        item { VideoSettingTile(Icons.Default.AutoAwesome, "Inside lighting", if (store.edgeLightingEnabled) store.edgeLightingStyle else "Off") { showInside = true } }
        item { VideoSettingTile(Icons.Default.BorderOuter, "Outside lighting", if (store.systemWideEdgeLighting) store.outsideEdgeLightingStyle else "Off") { showOutside = true } }
        item { VideoSettingTile(Icons.Default.Equalizer, "Audio", "10-band EQ • Bass • Virtualizer") { showEq = true } }
        item { VideoSettingTile(Icons.Default.Speed, "Playback", "Speed • Repeat • Sleep timer") { showPlayback = true } }
        item { VideoSettingTile(Icons.Default.Palette, "Appearance", if (store.customBackgroundEnabled) "Custom background" else "Pulse dark") { showAppearance = true } }
        item { VideoSettingTile(Icons.Default.Memory, "Immersive controls", "HUD • Hologram • Haptics • Pads") { showImmersive = true } }
        item { VideoSettingTile(Icons.Default.Refresh, "Rescan", "Refresh video library", onRescan) }
        item { VideoSettingTile(Icons.Default.MusicNote, "Switch to Music", "Open Music Player directly", onMusic) }
        item { VideoSettingTile(Icons.Default.School, "Tutorial & guide", "Music + Video quick guide", onTutorial) }
        item { VideoSettingTile(Icons.Default.Info, "About AURIX Video", "Version 3.5") { android.widget.Toast.makeText(context, "AURIX v3.5 • Music + Video • By Developer Vinit Jain", android.widget.Toast.LENGTH_LONG).show() } }
    }
    if (showImmersive) ImmersiveSettingsDialog(store, onDismiss = { showImmersive = false })
    if (showInside) EdgeLightingSettingsDialog(
        title = "Inside video lighting", enabled = store.edgeLightingEnabled, onEnabled = { store.edgeLightingEnabled = it },
        color = store.edgeLightingColor, width = store.edgeLightingWidth, intensity = store.edgeLightingIntensity, speed = store.edgeLightingSpeed, style = store.edgeLightingStyle,
        onStyle = { store.edgeLightingStyle = it }, onColor = { store.edgeLightingColor = it }, onWidth = { store.edgeLightingWidth = it }, onIntensity = { store.edgeLightingIntensity = it }, onSpeed = { store.edgeLightingSpeed = it },
        note = "Uses the same working Pulse edge-lighting engine inside video playback.", onDismiss = { showInside = false }
    )
    if (showOutside) EdgeLightingSettingsDialog(
        title = "Outside video lighting", enabled = store.systemWideEdgeLighting,
        onEnabled = { enabled ->
            if (enabled && !Settings.canDrawOverlays(context)) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            } else {
                store.systemWideEdgeLighting = enabled
                val i = Intent(context, EdgeOverlayService::class.java)
                if (enabled) context.startService(i) else context.stopService(i)
            }
        },
        color = store.outsideEdgeLightingColor, width = store.outsideEdgeLightingWidth, intensity = store.outsideEdgeLightingIntensity, speed = store.outsideEdgeLightingSpeed, style = store.outsideEdgeLightingStyle,
        onStyle = { store.outsideEdgeLightingStyle = it }, onColor = { store.outsideEdgeLightingColor = it }, onWidth = { store.outsideEdgeLightingWidth = it }, onIntensity = { store.outsideEdgeLightingIntensity = it }, onSpeed = { store.outsideEdgeLightingSpeed = it },
        note = "Independent outside lighting with its own color, effect, width, intensity and speed.", onDismiss = { showOutside = false }
    )
    if (showEq) PulseEqualizerDialog(store, onDismiss = { showEq = false })
    if (showPlayback) VideoPlaybackSettingsDialog(prefs = prefs, onDismiss = { showPlayback = false })
    if (showAppearance) {
        AlertDialog(
            onDismissRequest = { showAppearance = false },
            title = { Text("Video appearance") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("Pure black", Modifier.weight(1f)); Switch(store.pureBlack, { store.pureBlack = it; if (it) store.customBackgroundEnabled = false }) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("Custom background", Modifier.weight(1f)); Switch(store.customBackgroundEnabled, { store.customBackgroundEnabled = it; if (it) store.pureBlack = false }) }
                    if (store.customBackgroundEnabled) BackgroundColorCustomizer(store.backgroundColor) { store.backgroundColor = it }
                }
            },
            confirmButton = { TextButton(onClick = { showAppearance = false }) { Text("Done") } }
        )
    }
}

@Composable
private fun VideoPlaybackSettingsDialog(prefs: android.content.SharedPreferences, onDismiss: () -> Unit) {
    var speed by remember { mutableFloatStateOf(prefs.getFloat("speed", 1f)) }
    var repeat by remember { mutableStateOf(prefs.getBoolean("repeat", false)) }
    var sleepEnd by remember { mutableLongStateOf(prefs.getLong("sleep_end", 0L)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Video playback") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Speed ${"%.2f".format(speed)}×", fontWeight = FontWeight.Bold)
                Slider(speed, { speed = it; prefs.edit().putFloat("speed", it).apply() }, valueRange = 0.5f..2f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Repeat current video", Modifier.weight(1f))
                    Switch(repeat, { repeat = it; prefs.edit().putBoolean("repeat", it).apply() })
                }
                Text("Sleep timer", fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 60).forEach { min ->
                        AssistChip(onClick = {
                            sleepEnd = System.currentTimeMillis() + min * 60_000L
                            prefs.edit().putLong("sleep_end", sleepEnd).apply()
                        }, label = { Text("$min min") })
                    }
                }
                OutlinedButton(onClick = { sleepEnd = 0L; prefs.edit().putLong("sleep_end", 0L).apply() }, modifier = Modifier.fillMaxWidth()) { Text("Cancel sleep timer") }
                Text("These settings are applied when you open a video. The same controls are also available during playback.", color = Color.Gray, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun VideoSettingTile(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().height(126.dp).clickable(onClick = onClick), shape = RoundedCornerShape(22.dp), tonalElevation = 2.dp) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) { Icon(icon, null, Modifier.size(28.dp)); Column { Text(title, fontWeight = FontWeight.Bold); Text(subtitle, color = Color.Gray, fontSize = 12.sp, maxLines = 2) } }
    }
}

@Composable
private fun VideoEdgeOverlay(store: AppStateStore) {
    val transition = rememberInfiniteTransition(label = "videoEdge")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween((1800 / store.edgeLightingSpeed).roundToInt().coerceAtLeast(500), easing = LinearEasing)), label = "phase")
    val c = Color(store.edgeLightingColor).copy(alpha = store.edgeLightingIntensity)
    Canvas(Modifier.fillMaxSize()) {
        val w = store.edgeLightingWidth.dp.toPx()
        val inset = w / 2
        val style = store.edgeLightingStyle
        when (style) {
            "Beat Flash" -> {
                val hit = if ((phase * 8f).toInt() % 2 == 0) 1f else .15f
                drawRoundRect(c.copy(alpha = store.edgeLightingIntensity * hit), topLeft = Offset(inset, inset), size = Size(size.width - w, size.height - w), cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx()), style = Stroke(w * (1.1f + hit)))
            }
            "Glitter", "Fireworks" -> {
                repeat(if (style == "Glitter") 30 else 18) { i ->
                    val y = ((i * 83f + phase * size.height) % size.height)
                    val x = if (i % 2 == 0) inset else size.width - inset
                    drawCircle(c, radius = w * if (style == "Glitter") .28f else .55f, center = Offset(x, y))
                }
            }
            "Bubble", "Heart" -> repeat(12) { i ->
                val y = ((i * 127f + phase * size.height) % size.height)
                val x = if (i % 2 == 0) inset * 1.5f else size.width - inset * 1.5f
                drawCircle(c, radius = w * .7f, center = Offset(x, y))
            }
            "Eclipse", "Spotlight" -> {
                val y = phase * size.height
                drawLine(c, Offset(0f, y), Offset(size.width * .22f, y), strokeWidth = w * 1.6f)
                drawLine(c, Offset(size.width, size.height - y), Offset(size.width * .78f, size.height - y), strokeWidth = w * 1.6f)
            }
            else -> drawRoundRect(c, topLeft = Offset(inset, inset), size = Size(size.width - w, size.height - w), cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx()), style = Stroke(w))
        }
    }
}

private fun loadIdSet(prefs: android.content.SharedPreferences, key: String): Set<Long> = prefs.getStringSet(key, emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
private fun saveIdSet(prefs: android.content.SharedPreferences, key: String, ids: Set<Long>) = prefs.edit().putStringSet(key, ids.map { it.toString() }.toSet()).apply()
private fun toggleId(ids: Set<Long>, id: Long): Set<Long> = ids.toMutableSet().apply { if (!add(id)) remove(id) }
private fun loadIdList(prefs: android.content.SharedPreferences, key: String): List<Long> = prefs.getString(key, "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
private fun saveIdList(prefs: android.content.SharedPreferences, key: String, ids: List<Long>) = prefs.edit().putString(key, ids.joinToString(",")).apply()
private fun formatVideoMs(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60; return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec) }
