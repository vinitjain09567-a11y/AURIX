package com.pulse.player

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.filled.Movie
import android.content.pm.PackageManager
import android.media.audiofx.AudioEffect
import android.media.MediaMetadataRetriever
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Window
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.util.Calendar
import kotlin.math.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : FragmentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val controllerState = MutableStateFlow<MediaController?>(null)
    private var lockState: MutableStateFlow<Boolean>? = null
    private val modeRequest = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestHighRefreshRate(window)
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync().also { future ->
            future.addListener({ runCatching { controllerState.value = future.get() } }, ContextCompat.getMainExecutor(this))
        }
        modeRequest.value = intent.getStringExtra("start_mode")
        val lockState = MutableStateFlow(AppStateStore(this).appLockEnabled)
        setContent {
            var showSplash by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) { delay(1300); showSplash = false }
            if (showSplash) PulseSplashScreen() else PulseRoot(controllerState, lockState, modeRequest, this)
        }
        this.lockState = lockState
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        modeRequest.value = intent.getStringExtra("start_mode")
    }

    override fun onStop() {
        super.onStop()
        val store = AppStateStore(this)
        if (store.appLockEnabled) lockState?.value = true
    }

    override fun onDestroy() {
        controllerFuture?.let(MediaController::releaseFuture)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        val store = AppStateStore(this)
        if (store.systemWideEdgeLighting && android.provider.Settings.canDrawOverlays(this) && controllerState.value?.isPlaying == true) {
            startService(Intent(this, EdgeOverlayService::class.java))
        }
    }

    private fun requestHighRefreshRate(window: Window) {
        if (Build.VERSION.SDK_INT >= 30) {
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = display?.supportedModes?.maxByOrNull { it.refreshRate }?.modeId ?: 0
            }
        }
    }
}

data class LibraryDetail(val title: String, val songs: List<Song>)

@Composable
private fun PulseRoot(
    controllerFlow: MutableStateFlow<MediaController?>,
    lockState: MutableStateFlow<Boolean>,
    modeRequest: MutableStateFlow<String?>,
    activity: FragmentActivity
) {
    val locked by lockState.collectAsStateWithLifecycle()
    val store = remember { AppStateStore(activity) }
    var showFirstRunTutorial by remember { mutableStateOf(store.shouldShowFirstRunTutorial()) }
    when {
        showFirstRunTutorial -> PulseTutorialScreen(
            onDone = {
                store.tutorialSeen = true
                showFirstRunTutorial = false
            },
            allowSkip = true
        )
        locked && store.appLockEnabled && store.hasPin() -> PulseLockScreen(store, activity) { lockState.value = false }
        else -> {
            val requestedMode by modeRequest.collectAsStateWithLifecycle()
            var mode by remember { mutableStateOf<String?>(requestedMode) }
            LaunchedEffect(requestedMode) {
                if (requestedMode == "music") mode = "music"
            }
            if (mode == "music") PulseApp(controllerFlow)
            else PulseModeChooser(
                onMusic = { mode = "music" },
                onVideo = { activity.startActivity(Intent(activity, VideoActivity::class.java)) }
            )
        }
    }
}

@Composable
internal fun PulseTutorialScreen(onDone: () -> Unit, allowSkip: Boolean) {
    data class TutorialPage(val icon: androidx.compose.ui.graphics.vector.ImageVector, val section: String, val title: String, val tips: List<String>)
    val pages = remember {
        listOf(
            TutorialPage(Icons.Default.MusicNote, "MUSIC 1/2", "Music Player", listOf(
                "Home, Library and Search keep local songs easy to find.",
                "Tap the mini player for Now Playing, queue and playback controls.",
                "Favorites, folders, artists, albums and recent tracks are saved locally."
            )),
            TutorialPage(Icons.Default.AutoAwesome, "MUSIC 2/2", "Music tools", listOf(
                "10-band EQ, speed, A-B loop, sleep timer and Inside/Outside lighting.",
                "Offline Lyrics can automatically search and cache your library.",
                "Immersive HUD, hologram, haptics, pads, appearance and App Lock are in Settings."
            )),
            TutorialPage(Icons.Default.Movie, "VIDEO 1/2", "Video Player", listOf(
                "Home, Library and Search scan videos stored on your phone.",
                "Use thumbnails, favorites, folders, recent videos and List/Grid view.",
                "Playback includes resume, seek, fullscreen, repeat and speed controls."
            )),
            TutorialPage(Icons.Default.Settings, "VIDEO 2/2", "Video tools", listOf(
                "Video supports working EQ, sleep timer, appearance and Inside/Outside lighting.",
                "Immersive controls are available where they work with video playback.",
                "Switch between Music and Video directly from Settings — no app restart needed."
            ))
        )
    }
    var page by remember { mutableIntStateOf(0) }
    val item = pages[page]
    MaterialTheme(colorScheme = darkColorScheme(background = Color.Black, surface = Color.Black, primary = Color(0xFFB7C9FF))) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("PULSE QUICK GUIDE", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(item.section, fontSize = 12.sp, color = Color.White.copy(alpha = .58f))
                    }
                    if (allowSkip && page < pages.lastIndex) TextButton(onClick = onDone) { Text("Skip") }
                }
                Spacer(Modifier.height(18.dp))
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = .14f), modifier = Modifier.size(82.dp).align(Alignment.CenterHorizontally)) {
                    Box(contentAlignment = Alignment.Center) { Icon(item.icon, null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary) }
                }
                Spacer(Modifier.height(18.dp))
                Text(item.title, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                item.tips.forEach { tip ->
                    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(9.dp))
                        Text(tip, fontSize = 14.sp, color = Color.White.copy(alpha = .9f), lineHeight = 19.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    pages.indices.forEach { i ->
                        Box(Modifier.padding(horizontal = 4.dp).size(if (i == page) 20.dp else 8.dp, 8.dp).clip(RoundedCornerShape(50)).background(if (i == page) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .25f)))
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (page > 0) OutlinedButton(onClick = { page-- }, modifier = Modifier.weight(1f).height(50.dp)) { Text("Back") }
                    Button(onClick = { if (page < pages.lastIndex) page++ else onDone() }, modifier = Modifier.weight(1f).height(50.dp)) {
                        Text(if (page == pages.lastIndex) "Choose Player" else "Next")
                    }
                }
            }
        }
    }
}


@Composable
private fun PulseLockScreen(store: AppStateStore, activity: FragmentActivity, onUnlocked: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val canBiometric = remember {
        BiometricManager.from(activity).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun biometric() {
        if (!canBiometric || !store.biometricUnlockEnabled) return
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onUnlocked()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED && errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                        error = errString.toString()
                    }
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Pulse")
            .setSubtitle("Use your fingerprint or face")
            .setNegativeButtonText("Use 4-digit PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build()
        prompt.authenticate(info)
    }

    LaunchedEffect(Unit) {
        if (store.biometricUnlockEnabled && canBiometric) biometric()
    }

    Surface(Modifier.fillMaxSize(), color = Color.Black) {
        Column(
            Modifier.fillMaxSize().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Default.Lock, null, modifier = Modifier.size(58.dp), tint = Color.White)
            Spacer(Modifier.height(18.dp))
            Text("Pulse is locked", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(
                "Enter your 4-digit PIN",
                color = Color.White.copy(alpha = .72f),
                modifier = Modifier.padding(top = 6.dp, bottom = 20.dp)
            )
            OutlinedTextField(
                value = pin,
                onValueChange = { value ->
                    pin = value.filter(Char::isDigit).take(4)
                    error = ""
                    if (pin.length == 4 && store.verifyPin(pin)) onUnlocked()
                },
                singleLine = true,
                label = { Text("PIN") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                isError = error.isNotEmpty(),
                supportingText = { if (error.isNotEmpty()) Text(error) },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { if (store.verifyPin(pin)) onUnlocked() else error = "Incorrect PIN" },
                enabled = pin.length == 4,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            ) {
                Text("Unlock")
            }
            if (store.biometricUnlockEnabled && canBiometric) {
                OutlinedButton(
                    onClick = { biometric() },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                ) {
                    Icon(Icons.Default.Fingerprint, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Use fingerprint / face")
                }
            }
        }
    }
}

@Composable
private fun PulseModeChooser(onMusic: () -> Unit, onVideo: () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(background = Color.Black, surface = Color.Black)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Column(Modifier.align(Alignment.Center).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.aurix_icon), "AURIX", Modifier.size(104.dp))
                Spacer(Modifier.height(18.dp)); Text("Choose Player", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(30.dp))
                Button(onClick=onMusic, modifier=Modifier.fillMaxWidth().height(68.dp)) { Icon(Icons.Default.MusicNote,null); Spacer(Modifier.width(12.dp)); Text("Music Player",fontSize=18.sp) }
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick=onVideo, modifier=Modifier.fillMaxWidth().height(68.dp)) { Icon(Icons.Default.Movie,null); Spacer(Modifier.width(12.dp)); Text("Video Player",fontSize=18.sp) }
            }
            Text("By Developer Vinit Jain", color=Color.White.copy(alpha=.8f), modifier=Modifier.align(Alignment.BottomCenter).padding(bottom=34.dp))
        }
    }
}

@Composable
private fun PulseSplashScreen() {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.aurix_branding),
                contentDescription = "AURIX - PLAY EVERYTHING",
                modifier = Modifier.fillMaxWidth(.82f).heightIn(max = 520.dp),
                contentScale = ContentScale.Fit
            )
        }
        Text(
            "By Developer Vinit Jain",
            color = Color.White.copy(alpha = .82f),
            fontSize = 15.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 34.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PulseApp(controllerFlow: MutableStateFlow<MediaController?>) {
    val context = LocalContext.current
    val controller by controllerFlow.collectAsStateWithLifecycle()
    val store = remember { AppStateStore(context) }
    var songs by remember { mutableStateOf(emptyList<Song>()) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<LibraryDetail?>(null) }
    var query by remember { mutableStateOf("") }
    var stateVersion by remember { mutableIntStateOf(0) }
    var minimalist by remember { mutableStateOf(store.minimalist) }
    var pureBlack by remember { mutableStateOf(store.pureBlack) }
    var dynamicColor by remember { mutableStateOf(store.dynamicColor) }
    var customBackgroundEnabled by remember { mutableStateOf(store.customBackgroundEnabled) }
    var backgroundColor by remember { mutableIntStateOf(store.backgroundColor) }
    var smartCaching by remember { mutableStateOf(store.smartCaching) }
    var edgeLightingEnabled by remember { mutableStateOf(store.edgeLightingEnabled) }
    var edgeLightingColor by remember { mutableIntStateOf(store.edgeLightingColor) }
    var edgeLightingWidth by remember { mutableFloatStateOf(store.edgeLightingWidth) }
    var edgeLightingIntensity by remember { mutableFloatStateOf(store.edgeLightingIntensity) }
    var edgeLightingSpeed by remember { mutableFloatStateOf(store.edgeLightingSpeed) }
    var edgeLightingStyle by remember { mutableStateOf(store.edgeLightingStyle) }
    var systemWideEdge by remember { mutableStateOf(store.systemWideEdgeLighting) }
    var outsideEdgeColor by remember { mutableIntStateOf(store.outsideEdgeLightingColor) }
    var outsideEdgeWidth by remember { mutableFloatStateOf(store.outsideEdgeLightingWidth) }
    var outsideEdgeIntensity by remember { mutableFloatStateOf(store.outsideEdgeLightingIntensity) }
    var outsideEdgeSpeed by remember { mutableFloatStateOf(store.outsideEdgeLightingSpeed) }
    var outsideEdgeStyle by remember { mutableStateOf(store.outsideEdgeLightingStyle) }
    var pendingDeleteIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showTutorial by remember { mutableStateOf(false) }

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    val rescan = {
        songs = MusicRepository(context).scan()
        Toast.makeText(context, "Found ${songs.size} songs", Toast.LENGTH_SHORT).show()
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) rescan() }
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            if (controller?.currentMediaItem?.mediaId?.toLongOrNull() in pendingDeleteIds) controller?.stop()
            pendingDeleteIds = emptySet()
            rescan()
            Toast.makeText(context, "Song permanently deleted", Toast.LENGTH_SHORT).show()
        } else {
            pendingDeleteIds = emptySet()
            Toast.makeText(context, "Delete cancelled", Toast.LENGTH_SHORT).show()
        }
    }
    val requestDeleteSongs: (List<Song>) -> Unit = { selectedSongs ->
        if (selectedSongs.isNotEmpty()) {
            val uris = selectedSongs.map { Uri.parse(it.uri) }
            pendingDeleteIds = selectedSongs.map { it.id }.toSet()
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val pending = MediaStore.createDeleteRequest(context.contentResolver, uris)
                    deleteLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    var deleted = 0
                    selectedSongs.forEach { song ->
                        try { deleted += context.contentResolver.delete(Uri.parse(song.uri), null, null) } catch (_: Exception) { }
                    }
                    if (controller?.currentMediaItem?.mediaId?.toLongOrNull() in pendingDeleteIds) controller?.stop()
                    pendingDeleteIds = emptySet()
                    rescan()
                    Toast.makeText(context, "$deleted song(s) permanently deleted", Toast.LENGTH_SHORT).show()
                }
            } catch (e: RecoverableSecurityException) {
                deleteLauncher.launch(IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build())
            } catch (e: SecurityException) {
                pendingDeleteIds = emptySet()
                Toast.makeText(context, "Android did not allow deleting these files", Toast.LENGTH_LONG).show()
            }
        }
    }
    val requestDeleteSong: (Song) -> Unit = { song -> requestDeleteSongs(listOf(song)) }


    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) songs = MusicRepository(context).scan()
        else launcher.launch(permission)
    }

    // Pulse v3.3: automatically build the offline lyric cache after the library is available.
    LaunchedEffect(songs, store.autoLyricsEnabled, store.autoLyricsWifiOnly) {
        if (songs.isNotEmpty() && store.autoLyricsEnabled && isInternetAvailable(context)) {
            val wifiAllowed = !store.autoLyricsWifiOnly || AutoLyricsManager.isOnWifi(context)
            val twelveHours = 12L * 60L * 60L * 1000L
            if (wifiAllowed && System.currentTimeMillis() - store.lastAutoLyricsScanMs > twelveHours) {
                AutoLyricsManager.downloadAll(context, songs, store.autoLyricsOverwrite)
                store.lastAutoLyricsScanMs = System.currentTimeMillis()
            }
        }
    }

    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                mediaItem?.mediaId?.toLongOrNull()?.let { store.recordPlay(it); stateVersion++ }
            }
        }
        controller?.addListener(listener)
        onDispose { controller?.removeListener(listener) }
    }

    val baseBackground = when {
        pureBlack -> Color.Black
        customBackgroundEnabled -> Color(backgroundColor)
        else -> Color.Black
    }
    val foreground = if (baseBackground.luminance() > .45f) Color.Black else Color.White
    val variant = if (foreground == Color.White) baseBackground.copy(alpha = 1f).let {
        Color(
            red = (it.red + .07f).coerceAtMost(1f),
            green = (it.green + .07f).coerceAtMost(1f),
            blue = (it.blue + .07f).coerceAtMost(1f)
        )
    } else baseBackground.copy(alpha = 1f).let {
        Color(
            red = (it.red - .07f).coerceAtLeast(0f),
            green = (it.green - .07f).coerceAtLeast(0f),
            blue = (it.blue - .07f).coerceAtLeast(0f)
        )
    }
    val scheme = darkColorScheme(
        background = baseBackground,
        surface = baseBackground,
        surfaceVariant = variant,
        onBackground = foreground,
        onSurface = foreground,
        onSurfaceVariant = foreground,
        primary = Color(0xFFB7C9FF),
        onPrimary = Color.Black,
        secondaryContainer = Color(0xFF171717),
        onSecondaryContainer = Color.White
    )

    if (showTutorial) {
        PulseTutorialScreen(onDone = { showTutorial = false }, allowSkip = true)
        return
    }

    BackHandler(enabled = expanded || detail != null || selectedTab != 0) {
        when {
            expanded -> { expanded = false; detail = null; selectedTab = 0 }
            detail != null -> detail = null
            selectedTab != 0 -> selectedTab = 0
        }
    }

    MaterialTheme(colorScheme = scheme) {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
            topBar = { TopAppBar(title = { Text("＋ AURIX", fontWeight = FontWeight.Bold) }) },
            bottomBar = {
                Column {
                    MiniPlayer(controller, songs, minimalist, onExpand = { expanded = true })
                    NavigationBar {
                        val tabs = listOf("Home", "Library", "Search", "Settings")
                        val icons = listOf(Icons.Default.Home, Icons.Default.LibraryMusic, Icons.Default.Search, Icons.Default.Settings)
                        tabs.forEachIndexed { i, title ->
                            NavigationBarItem(
                                selected = selectedTab == i,
                                onClick = { selectedTab = i; detail = null; expanded = false },
                                icon = { Icon(icons[i], null) },
                                label = { Text(title) }
                            )
                        }
                    }
                }
            }
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                val currentDetail = detail
                if (currentDetail != null) {
                    DetailScreen(
                        detail = currentDetail,
                        controller = controller,
                        store = store,
                        stateVersion = stateVersion,
                        onStateChange = { stateVersion++ },
                        onDeleteSong = requestDeleteSong,
                        onDeleteSongs = requestDeleteSongs,
                        onBack = { detail = null }
                    )
                } else {
                    when (selectedTab) {
                        0 -> HomeScreen(songs, controller, store, stateVersion) { title, list -> detail = LibraryDetail(title, list) }
                        1 -> LibraryScreen(songs, controller, store, stateVersion, { stateVersion++ }, requestDeleteSong, requestDeleteSongs) { title, list -> detail = LibraryDetail(title, list) }
                        2 -> SearchScreen(songs, query, { query = it }, controller, store, stateVersion, { stateVersion++ }, requestDeleteSong) { title, list -> detail = LibraryDetail(title, list) }
                        3 -> SettingsScreen(
                            minimalist, { minimalist = it; store.minimalist = it },
                            pureBlack, { pureBlack = it; store.pureBlack = it },
                            dynamicColor, { dynamicColor = it; store.dynamicColor = it },
                            customBackgroundEnabled, { customBackgroundEnabled = it; store.customBackgroundEnabled = it },
                            backgroundColor, { backgroundColor = it; store.backgroundColor = it },
                            smartCaching, { smartCaching = it; store.smartCaching = it; Toast.makeText(context, "Smart caching ${if (it) "enabled" else "reduced"} for next playback session", Toast.LENGTH_SHORT).show() },
                            onRescan = rescan,
                            edgeLightingEnabled = edgeLightingEnabled,
                            onEdgeLightingEnabled = { edgeLightingEnabled = it; store.edgeLightingEnabled = it },
                            edgeLightingColor = edgeLightingColor,
                            onEdgeLightingColor = { edgeLightingColor = it; store.edgeLightingColor = it },
                            edgeLightingWidth = edgeLightingWidth,
                            onEdgeLightingWidth = { edgeLightingWidth = it; store.edgeLightingWidth = it },
                            edgeLightingIntensity = edgeLightingIntensity,
                            onEdgeLightingIntensity = { edgeLightingIntensity = it; store.edgeLightingIntensity = it },
                            edgeLightingSpeed = edgeLightingSpeed,
                            onEdgeLightingSpeed = { edgeLightingSpeed = it; store.edgeLightingSpeed = it },
                            edgeLightingStyle = edgeLightingStyle,
                            onEdgeLightingStyle = { edgeLightingStyle = it; store.edgeLightingStyle = it },
                            systemWideEdge = systemWideEdge,
                            outsideEdgeColor = outsideEdgeColor,
                            onOutsideEdgeColor = { outsideEdgeColor = it; store.outsideEdgeLightingColor = it },
                            outsideEdgeWidth = outsideEdgeWidth,
                            onOutsideEdgeWidth = { outsideEdgeWidth = it; store.outsideEdgeLightingWidth = it },
                            outsideEdgeIntensity = outsideEdgeIntensity,
                            onOutsideEdgeIntensity = { outsideEdgeIntensity = it; store.outsideEdgeLightingIntensity = it },
                            outsideEdgeSpeed = outsideEdgeSpeed,
                            onOutsideEdgeSpeed = { outsideEdgeSpeed = it; store.outsideEdgeLightingSpeed = it },
                            outsideEdgeStyle = outsideEdgeStyle,
                            onOutsideEdgeStyle = { outsideEdgeStyle = it; store.outsideEdgeLightingStyle = it },
                            controller = controller,
                            onOpenTutorial = { showTutorial = true },
                            onOpenVideo = { context.startActivity(Intent(context, VideoActivity::class.java)) },
                            onSystemWideEdge = { enabled ->
                                if (enabled && !android.provider.Settings.canDrawOverlays(context)) {
                                    val intent = Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}"))
                                    context.startActivity(intent)
                                    Toast.makeText(context, "Allow Display over other apps, then enable this switch again", Toast.LENGTH_LONG).show()
                                } else {
                                    systemWideEdge = enabled
                                    store.systemWideEdgeLighting = enabled
                                    val overlayIntent = Intent(context, EdgeOverlayService::class.java)
                                    if (enabled && controller?.isPlaying == true) {
                                        context.startService(overlayIntent)
                                    } else if (!enabled) {
                                        context.stopService(overlayIntent)
                                    }
                                }
                            }
                        )
                    }
                }
                if (expanded) {
                    NowPlayingScreen(
                        controller = controller,
                        songs = songs,
                        store = store,
                        stateVersion = stateVersion,
                        onStateChange = { stateVersion++ },
                        onDeleteSong = requestDeleteSong,
                        onCollapse = { expanded = false; selectedTab = 0; detail = null }
                    )
                }
            }
            }
            LiquidRippleTransition(trigger = selectedTab, enabled = store.liquidTransitionsEnabled)
            EdgeLightingOverlay(
                controller = controller,
                enabled = edgeLightingEnabled && !minimalist,
                color = Color(edgeLightingColor),
                widthDp = edgeLightingWidth,
                intensity = edgeLightingIntensity,
                speed = edgeLightingSpeed,
                style = edgeLightingStyle
            )
        }
    }
}

@Composable
private fun HomeScreen(
    songs: List<Song>, controller: MediaController?, store: AppStateStore, stateVersion: Int,
    onOpen: (String, List<Song>) -> Unit
) {
    stateVersion.hashCode()
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greeting = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Good night" }
    val liked = songs.filter { store.likedIds().contains(it.id) }
    val most = songs.filter { store.playCount(it.id) > 0 }.sortedByDescending { store.playCount(it.id) }
    val recent = idsToSongs(store.recentIds(), songs)
    val recentlyAdded = songs.sortedByDescending { it.dateAddedSeconds }
    val downloads = songs.filter { it.folder.contains("download", true) }
    val quickCards = listOf(
        "Liked Songs" to liked,
        "Most Played" to most,
        "Recently Added" to recentlyAdded,
        "Downloads" to downloads,
        "Focus Mix" to smartMix(songs, 0),
        "Workout" to smartMix(songs, 1),
        "Chill" to smartMix(songs, 2),
        "Sleep" to smartMix(songs, 3)
    )

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Text(greeting, fontSize = 28.sp, fontWeight = FontWeight.Bold) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                quickCards.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (title, list) -> QuickCard(title, Modifier.weight(1f)) { onOpen(title, list) } }
                    }
                }
            }
        }
        item { Text("Recently played", fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
        if (recent.isEmpty()) item { Text("Play a song and it will appear here.", style = MaterialTheme.typography.bodyMedium) }
        else item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(recent.take(12), key = { it.id }) { song -> AlbumCard(song) { playSong(song, songs, controller) } }
            }
        }
    }
}

@Composable
private fun QuickCard(title: String, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Surface(modifier.height(64.dp).clickable(onClick = onClick), shape = RoundedCornerShape(16.dp), tonalElevation = 2.dp) {
        Box(Modifier.padding(14.dp), contentAlignment = Alignment.CenterStart) { Text(title, fontWeight = FontWeight.Medium) }
    }
}

@Composable
private fun AlbumCard(song: Song, onClick: () -> Unit) {
    Column(Modifier.width(150.dp).clickable(onClick = onClick)) {
        SongArtwork(
            song = song,
            modifier = Modifier.size(150.dp),
            cornerRadius = 22
        )
        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
        Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LibraryScreen(
    songs: List<Song>, controller: MediaController?, store: AppStateStore, stateVersion: Int,
    onStateChange: () -> Unit,
    onDeleteSong: (Song) -> Unit,
    onDeleteSongs: (List<Song>) -> Unit,
    onOpen: (String, List<Song>) -> Unit
) {
    stateVersion.hashCode()
    var tab by remember { mutableIntStateOf(3) }
    val names = listOf("Playlists", "Artists", "Albums", "Songs", "Folders")
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            names.forEachIndexed { i, n -> FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(n) }, modifier = Modifier.padding(4.dp)) }
        }
        when (tab) {
            0 -> {
                val liked = songs.filter { store.likedIds().contains(it.id) }
                val most = songs.filter { store.playCount(it.id) > 0 }.sortedByDescending { store.playCount(it.id) }
                val queue = idsToSongs(store.quickQueueIds(), songs)
                CategoryList(listOf("Liked Songs" to liked, "Most Played" to most, "Quick Queue" to queue), Icons.Default.PlaylistPlay, onOpen)
            }
            1 -> CategoryList(songs.groupBy { it.artist }.toSortedMap().map { it.key to it.value }, Icons.Default.Person, onOpen)
            2 -> CategoryList(songs.groupBy { it.album }.toSortedMap().map { it.key to it.value }, Icons.Default.Album, onOpen)
            4 -> CategoryList(songs.groupBy { it.folder }.toSortedMap().map { it.key to it.value }, Icons.Default.Folder, onOpen)
            else -> SongList(songs, controller, store, stateVersion, onStateChange, onDeleteSong, onDeleteSongs)
        }
    }
}

@Composable
private fun CategoryList(items: List<Pair<String, List<Song>>>, icon: androidx.compose.ui.graphics.vector.ImageVector, onOpen: (String, List<Song>) -> Unit) {
    LazyColumn {
        items(items, key = { it.first }) { item ->
            ListItem(
                headlineContent = { Text(item.first) },
                supportingContent = { Text("${item.second.size} songs") },
                leadingContent = { Icon(icon, null) },
                trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                modifier = Modifier.clickable { onOpen(item.first, item.second) }
            )
        }
    }
}

@Composable
private fun DetailScreen(
    detail: LibraryDetail, controller: MediaController?, store: AppStateStore, stateVersion: Int,
    onStateChange: () -> Unit, onDeleteSong: (Song) -> Unit, onDeleteSongs: (List<Song>) -> Unit, onBack: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.Default.ArrowBack, null) }
            Text(detail.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (detail.songs.isNotEmpty()) IconButton({ playSong(detail.songs.first(), detail.songs, controller) }) { Icon(Icons.Default.PlayArrow, null) }
        }
        if (detail.songs.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No songs here yet") }
        else SongList(detail.songs, controller, store, stateVersion, onStateChange, onDeleteSong, onDeleteSongs)
    }
}

@Composable
private fun SongList(
    songs: List<Song>, controller: MediaController?, store: AppStateStore, stateVersion: Int,
    onStateChange: () -> Unit, onDeleteSong: (Song) -> Unit, onDeleteSongs: (List<Song>) -> Unit
) {
    stateVersion.hashCode()
    val liked = store.likedIds()
    val context = LocalContext.current
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    var gridView by remember { mutableStateOf(store.libraryGridView) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                IconButton({ selectionMode = false; selectedIds = emptySet() }) { Icon(Icons.Default.Close, "Cancel selection") }
                Text("${selectedIds.size} selected", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                TextButton({ selectedIds = songs.map { it.id }.toSet() }) { Text("All") }
                if (selectedIds.size == songs.size && songs.isNotEmpty()) TextButton({ selectedIds = emptySet() }) { Text("Clear") }
            } else {
                Text("${songs.size} songs", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                IconButton({ gridView = false; store.libraryGridView = false }) {
                    Icon(Icons.Default.ViewList, "List view", tint = if (!gridView) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                }
                IconButton({ gridView = true; store.libraryGridView = true }) {
                    Icon(Icons.Default.GridView, "Grid view", tint = if (gridView) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                }
                IconButton(onClick = { selectionMode = true; selectedIds = songs.map { it.id }.toSet() }, enabled = songs.isNotEmpty()) {
                    Icon(Icons.Default.SelectAll, "Select all")
                }
            }
        }

        if (selectionMode) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(enabled = selectedIds.isNotEmpty(), onClick = {
                    selectedIds.forEach { store.addToQuickQueue(it) }; onStateChange()
                    Toast.makeText(context, "Added ${selectedIds.size} song(s) to Quick Queue", Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Default.QueueMusic, null); Spacer(Modifier.width(4.dp)); Text("Queue") }
                TextButton(enabled = selectedIds.isNotEmpty(), onClick = {
                    selectedIds.filterNot { store.likedIds().contains(it) }.forEach { store.toggleLiked(it) }; onStateChange()
                }) { Icon(Icons.Default.Favorite, null); Spacer(Modifier.width(4.dp)); Text("Like") }
                TextButton(enabled = selectedIds.isNotEmpty(), onClick = { showBulkDeleteConfirm = true }) {
                    Icon(Icons.Default.DeleteForever, null); Spacer(Modifier.width(4.dp)); Text("Delete")
                }
            }
        }

        if (gridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(148.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                gridItems(songs, key = { it.id }) { song ->
                    val selected = selectedIds.contains(song.id)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        tonalElevation = if (selected) 6.dp else 1.dp,
                        modifier = Modifier.clickable {
                            if (selectionMode) selectedIds = if (selected) selectedIds - song.id else selectedIds + song.id
                            else playSong(song, songs, controller)
                        }
                    ) {
                        Column(Modifier.padding(9.dp)) {
                            Box {
                                SongArtwork(song, Modifier.fillMaxWidth().aspectRatio(1f), cornerRadius = 16)
                                if (selectionMode) Checkbox(
                                    checked = selected,
                                    onCheckedChange = { checked -> selectedIds = if (checked) selectedIds + song.id else selectedIds - song.id },
                                    modifier = Modifier.align(Alignment.TopEnd)
                                )
                            }
                            Spacer(Modifier.height(7.dp))
                            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            if (!selectionMode) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                IconButton({ store.toggleLiked(song.id); onStateChange() }, modifier = Modifier.size(34.dp)) {
                                    Icon(if (liked.contains(song.id)) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null)
                                }
                                IconButton({ onDeleteSong(song) }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.DeleteForever, "Delete") }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(songs, key = { it.id }) { song ->
                    val selected = selectedIds.contains(song.id)
                    ListItem(
                        headlineContent = { Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("${song.artist} • ${song.album}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = {
                            if (selectionMode) Checkbox(checked = selected, onCheckedChange = { checked -> selectedIds = if (checked) selectedIds + song.id else selectedIds - song.id })
                            else SongArtwork(song, Modifier.size(48.dp), cornerRadius = 12)
                        },
                        trailingContent = {
                            if (!selectionMode) Row {
                                IconButton({ store.toggleLiked(song.id); onStateChange() }) { Icon(if (liked.contains(song.id)) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null) }
                                IconButton({ store.addToQuickQueue(song.id); onStateChange(); Toast.makeText(context, "Added to Quick Queue", Toast.LENGTH_SHORT).show() }) { Icon(Icons.Default.QueueMusic, null) }
                                IconButton({ onDeleteSong(song) }) { Icon(Icons.Default.DeleteForever, "Delete permanently") }
                            }
                        },
                        modifier = Modifier.clickable {
                            if (selectionMode) selectedIds = if (selected) selectedIds - song.id else selectedIds + song.id
                            else playSong(song, songs, controller)
                        }
                    )
                }
            }
        }
    }

    if (showBulkDeleteConfirm) AlertDialog(
        onDismissRequest = { showBulkDeleteConfirm = false },
        title = { Text("Delete selected songs?") },
        text = { Text("${selectedIds.size} selected song(s) will be permanently removed from your phone. Android may ask for confirmation.") },
        confirmButton = { TextButton(onClick = {
            showBulkDeleteConfirm = false
            onDeleteSongs(selectedIds.mapNotNull { id -> songs.find { it.id == id } })
            selectionMode = false; selectedIds = emptySet()
        }) { Text("Delete permanently") } },
        dismissButton = { TextButton(onClick = { showBulkDeleteConfirm = false }) { Text("Cancel") } }
    )
}

@Composable
private fun SearchScreen(
    songs: List<Song>, query: String, onQuery: (String) -> Unit, controller: MediaController?,
    store: AppStateStore, stateVersion: Int, onStateChange: () -> Unit,
    onDeleteSong: (Song) -> Unit,
    onOpen: (String, List<Song>) -> Unit
) {
    Column(Modifier.padding(16.dp)) {
        OutlinedTextField(value = query, onValueChange = onQuery, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Search songs, artists, albums") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true)
        Spacer(Modifier.height(12.dp))
        if (query.isBlank()) {
            Text("Browse", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            val cards = listOf("Rock", "Hip-Hop", "Classical", "Focus", "Workout", "Chill")
            cards.chunked(2).forEachIndexed { rowIndex, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEachIndexed { col, name -> QuickCard(name, Modifier.weight(1f).padding(vertical = 4.dp)) { onOpen(name, smartMix(songs, rowIndex * 2 + col)) } }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Local browse mixes use your on-device library. Streaming can be connected later through a licensed provider.", style = MaterialTheme.typography.bodySmall)
        } else {
            val filtered = songs.filter { it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true) || it.folder.contains(query, true) }
            SongList(filtered, controller, store, stateVersion, onStateChange, onDeleteSong) { list -> list.forEach(onDeleteSong) }
        }
    }
}

@Composable
private fun SettingsScreen(
    minimalist: Boolean, onMinimalist: (Boolean) -> Unit,
    pureBlack: Boolean, onBlack: (Boolean) -> Unit,
    dynamicColor: Boolean, onDynamicColor: (Boolean) -> Unit,
    customBackgroundEnabled: Boolean, onCustomBackgroundEnabled: (Boolean) -> Unit,
    backgroundColor: Int, onBackgroundColor: (Int) -> Unit,
    smartCaching: Boolean, onSmartCaching: (Boolean) -> Unit,
    onRescan: () -> Unit,
    edgeLightingEnabled: Boolean, onEdgeLightingEnabled: (Boolean) -> Unit,
    edgeLightingColor: Int, onEdgeLightingColor: (Int) -> Unit,
    edgeLightingWidth: Float, onEdgeLightingWidth: (Float) -> Unit,
    edgeLightingIntensity: Float, onEdgeLightingIntensity: (Float) -> Unit,
    edgeLightingSpeed: Float, onEdgeLightingSpeed: (Float) -> Unit,
    edgeLightingStyle: String, onEdgeLightingStyle: (String) -> Unit,
    systemWideEdge: Boolean,
    outsideEdgeColor: Int, onOutsideEdgeColor: (Int) -> Unit,
    outsideEdgeWidth: Float, onOutsideEdgeWidth: (Float) -> Unit,
    outsideEdgeIntensity: Float, onOutsideEdgeIntensity: (Float) -> Unit,
    outsideEdgeSpeed: Float, onOutsideEdgeSpeed: (Float) -> Unit,
    outsideEdgeStyle: String, onOutsideEdgeStyle: (String) -> Unit,
    controller: MediaController?,
    onOpenTutorial: () -> Unit,
    onOpenVideo: () -> Unit,
    onSystemWideEdge: (Boolean) -> Unit
) {
    var showInsideEdge by remember { mutableStateOf(false) }
    var showOutsideEdge by remember { mutableStateOf(false) }
    var showEqualizerDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showPlaybackDialog by remember { mutableStateOf(false) }
    var showAppearanceDialog by remember { mutableStateOf(false) }
    var showAppLockDialog by remember { mutableStateOf(false) }
    var showAdvancedLab by remember { mutableStateOf(false) }
    var showImmersiveControls by remember { mutableStateOf(false) }
    var showLyricsManager by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val store = remember { AppStateStore(context) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SettingTile(Icons.Default.AutoAwesome, "Inside lighting", if (edgeLightingEnabled) edgeLightingStyle else "Off") { showInsideEdge = true } }
        item { SettingTile(Icons.Default.BorderOuter, "Outside lighting", if (systemWideEdge) outsideEdgeStyle else "Off") { showOutsideEdge = true } }
        item { SettingTile(Icons.Default.Equalizer, "Audio", "10-band EQ • Bass • Virtualizer") { showEqualizerDialog = true } }
        item { SettingTile(Icons.Default.Bedtime, "Sleep timer", "Fade-out • Track end") { showSleepDialog = true } }
        item { SettingTile(Icons.Default.Speed, "Speed", "0.5× – 2.0×") { showPlaybackDialog = true } }
        item { SettingTile(Icons.Default.Palette, "Appearance", if (customBackgroundEnabled) "Custom background" else "Black • Minimal UI") { showAppearanceDialog = true } }
        item { SettingTile(Icons.Default.Memory, "Immersive controls", "HUD • Hologram • Haptics • Pads") { showImmersiveControls = true } }
        item { SettingTile(Icons.Default.Subtitles, "Offline lyrics", if (store.autoLyricsEnabled) "Automatic • Library-wide" else "Automatic download off") { showLyricsManager = true } }
        item { SettingTile(Icons.Default.Lock, "App lock", if (store.appLockEnabled) "PIN • Biometrics" else "Off") { showAppLockDialog = true } }
        item { SettingTile(Icons.Default.Refresh, "Rescan", "Refresh music library", onRescan) }
        item { SettingTile(Icons.Default.Storage, "Caching", if (smartCaching) "Smart caching on" else "Light caching") { onSmartCaching(!smartCaching) } }
        item { SettingTile(Icons.Default.Movie, "Switch to Video", "Open Pulse Video directly") { onOpenVideo() } }
        item { SettingTile(Icons.Default.School, "Tutorial & guide", "Music + Video quick guide") { onOpenTutorial() } }
        item { SettingTile(Icons.Default.Info, "About AURIX", "Version 3.5") { Toast.makeText(context, "AURIX v3.5 • Music + Video • By Developer Vinit Jain", Toast.LENGTH_LONG).show() } }
    }

    if (showImmersiveControls) ImmersiveSettingsDialog(store = store, onDismiss = { showImmersiveControls = false })
    if (showLyricsManager) AutoLyricsSettingsDialog(store = store, onDismiss = { showLyricsManager = false })

    if (showInsideEdge) {
        EdgeLightingSettingsDialog(
            title = "Inside Pulse lighting",
            enabled = edgeLightingEnabled,
            onEnabled = onEdgeLightingEnabled,
            color = edgeLightingColor, width = edgeLightingWidth, intensity = edgeLightingIntensity,
            speed = edgeLightingSpeed, style = edgeLightingStyle,
            onStyle = onEdgeLightingStyle, onColor = onEdgeLightingColor, onWidth = onEdgeLightingWidth,
            onIntensity = onEdgeLightingIntensity, onSpeed = onEdgeLightingSpeed,
            note = "These settings apply only while Pulse is open.",
            onDismiss = { showInsideEdge = false }
        )
    }
    if (showOutsideEdge) {
        EdgeLightingSettingsDialog(
            title = "Outside Pulse lighting",
            enabled = systemWideEdge,
            onEnabled = onSystemWideEdge,
            color = outsideEdgeColor, width = outsideEdgeWidth, intensity = outsideEdgeIntensity,
            speed = outsideEdgeSpeed, style = outsideEdgeStyle,
            onStyle = onOutsideEdgeStyle, onColor = onOutsideEdgeColor, onWidth = onOutsideEdgeWidth,
            onIntensity = onOutsideEdgeIntensity, onSpeed = onOutsideEdgeSpeed,
            note = "Independent from inside lighting. Android overlay permission is required.",
            onDismiss = { showOutsideEdge = false }
        )
    }
    if (showEqualizerDialog) PulseEqualizerDialog(store = store, onDismiss = { showEqualizerDialog = false })
    if (showSleepDialog) SleepTimerDialog(store, controller, onDismiss = { showSleepDialog = false })
    if (showPlaybackDialog) PlaybackSpeedDialog(store, controller, onDismiss = { showPlaybackDialog = false })
    if (showAppearanceDialog) {
        Dialog(onDismissRequest = { showAppearanceDialog = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ showAppearanceDialog = false }) { Icon(Icons.Default.ArrowBack, null) }
                        Text("Appearance", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    }
                    SwitchRow("Minimalist UI", minimalist, onMinimalist, "Reduces decoration and animated effects")
                    SwitchRow("Pure black", pureBlack, { onBlack(it); if (it) onCustomBackgroundEnabled(false) }, "AMOLED-friendly pure black background")
                    SwitchRow("Custom background", customBackgroundEnabled, { onCustomBackgroundEnabled(it); if (it) onBlack(false) }, "Choose any background color you want")
                    if (customBackgroundEnabled) {
                        BackgroundColorCustomizer(backgroundColor, onBackgroundColor)
                    }
                    SwitchRow("Dynamic accents", dynamicColor, onDynamicColor, "Use adaptive accent colors where supported")
                }
            }
        }
    }
    if (showAppLockDialog) {
        AppLockSettingsDialog(store = store, onDismiss = { showAppLockDialog = false })
    }
    if (showAdvancedLab) {
        AdvancedLabDialog(store = store, controller = controller, onDismiss = { showAdvancedLab = false })
    }
}

@Composable
private fun AutoLyricsSettingsDialog(store: AppStateStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(store.autoLyricsEnabled) }
    var wifiOnly by remember { mutableStateOf(store.autoLyricsWifiOnly) }
    var overwrite by remember { mutableStateOf(store.autoLyricsOverwrite) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var current by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Dialog(onDismissRequest = { if (!running) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, enabled = !running) { Icon(Icons.Default.ArrowBack, null) }
                    Column {
                        Text("Automatic offline lyrics", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("Search the whole library and keep lyrics offline", style = MaterialTheme.typography.bodySmall)
                    }
                }
                SwitchRow("Auto-download lyrics", enabled, { enabled = it; store.autoLyricsEnabled = it }, "Runs automatically after Pulse scans your library")
                SwitchRow("Wi-Fi only", wifiOnly, { wifiOnly = it; store.autoLyricsWifiOnly = it }, "Avoid using mobile data for library-wide lyric downloads")
                SwitchRow("Overwrite cached lyrics", overwrite, { overwrite = it; store.autoLyricsOverwrite = it }, "Normally Pulse skips songs that already have offline lyrics")
                Button(
                    enabled = !running,
                    onClick = {
                        if (!isInternetAvailable(context)) {
                            Toast.makeText(context, "Connect to the internet first", Toast.LENGTH_SHORT).show()
                        } else if (wifiOnly && !AutoLyricsManager.isOnWifi(context)) {
                            Toast.makeText(context, "Wi-Fi only is enabled", Toast.LENGTH_SHORT).show()
                        } else {
                            running = true; summary = ""
                            scope.launch {
                                val library = withContext(Dispatchers.IO) { MusicRepository(context).scan() }
                                val result = AutoLyricsManager.downloadAll(context, library, overwrite) { done, count, title ->
                                    progress = done; total = count; current = title
                                }
                                store.lastAutoLyricsScanMs = System.currentTimeMillis()
                                summary = "Downloaded ${result.downloaded} • Already offline ${result.alreadyCached} • Not found ${result.notFound}"
                                running = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) { Text(if (running) "Downloading…" else "Download lyrics for all songs now") }
                if (running) {
                    LinearProgressIndicator(progress = { if (total > 0) progress.toFloat() / total else 0f }, modifier = Modifier.fillMaxWidth())
                    Text("$progress / $total  ${current.take(45)}", style = MaterialTheme.typography.bodySmall)
                }
                if (summary.isNotBlank()) Text(summary, color = MaterialTheme.colorScheme.primary)
                OutlinedButton(onClick = { AutoLyricsManager.clear(context); store.lastAutoLyricsScanMs = 0L; summary = "Offline lyric cache cleared" }, enabled = !running, modifier = Modifier.fillMaxWidth()) {
                    Text("Clear downloaded lyrics")
                }
                Text("Songs that cannot be matched are skipped instead of saving incorrect lyrics. Pulse can retry them on a later scan.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun BackgroundColorCustomizer(color: Int, onColor: (Int) -> Unit) {
    val palette = listOf(
        0xFF000000.toInt(), 0xFF10131A.toInt(), 0xFF102A43.toInt(), 0xFF183B2B.toInt(),
        0xFF3B1D47.toInt(), 0xFF4A1F24.toInt(), 0xFF3B2F1F.toInt(), 0xFF263238.toInt(),
        0xFF0B3558.toInt(), 0xFF33255A.toInt(), 0xFF4A2340.toInt(), 0xFF11403A.toInt()
    )
    var red by remember(color) { mutableFloatStateOf(android.graphics.Color.red(color).toFloat()) }
    var green by remember(color) { mutableFloatStateOf(android.graphics.Color.green(color).toFloat()) }
    var blue by remember(color) { mutableFloatStateOf(android.graphics.Color.blue(color).toFloat()) }
    fun apply() = onColor(android.graphics.Color.rgb(red.toInt(), green.toInt(), blue.toInt()))

    Text("Background palette", fontWeight = FontWeight.Bold)
    palette.chunked(6).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { c ->
                Surface(
                    modifier = Modifier.size(42.dp).clickable {
                        red = android.graphics.Color.red(c).toFloat()
                        green = android.graphics.Color.green(c).toFloat()
                        blue = android.graphics.Color.blue(c).toFloat()
                        onColor(c)
                    },
                    shape = RoundedCornerShape(50),
                    color = Color(c),
                    border = if (c == color) androidx.compose.foundation.BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .25f))
                ) {}
            }
        }
    }
    Text("Make your own background", fontWeight = FontWeight.Bold)
    Box(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(18.dp)).background(Color(android.graphics.Color.rgb(red.toInt(), green.toInt(), blue.toInt()))))
    Text("Red ${red.toInt()}"); Slider(red, { red = it; apply() }, valueRange = 0f..255f)
    Text("Green ${green.toInt()}"); Slider(green, { green = it; apply() }, valueRange = 0f..255f)
    Text("Blue ${blue.toInt()}"); Slider(blue, { blue = it; apply() }, valueRange = 0f..255f)
}

@Composable
private fun AppLockSettingsDialog(store: AppStateStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    var lockEnabled by remember { mutableStateOf(store.appLockEnabled) }
    var biometricEnabled by remember { mutableStateOf(store.biometricUnlockEnabled) }
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val biometricAvailable = remember(activity) {
        activity != null && BiometricManager.from(activity).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onDismiss) { Icon(Icons.Default.ArrowBack, null) }
                    Text("App Lock", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
                Text("Protect Pulse with a 4-digit PIN. You can also unlock with an enrolled fingerprint or face supported by Android.", style = MaterialTheme.typography.bodyMedium)

                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit).take(4); message = "" },
                    label = { Text(if (store.hasPin()) "New 4-digit PIN" else "Create 4-digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { confirmPin = it.filter(Char::isDigit).take(4); message = "" },
                    label = { Text("Confirm PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        when {
                            pin.length != 4 -> message = "PIN must be exactly 4 digits"
                            pin != confirmPin -> message = "PINs do not match"
                            else -> {
                                store.setPin(pin)
                                store.appLockEnabled = true
                                lockEnabled = true
                                pin = ""; confirmPin = ""
                                message = "PIN saved. App lock is on."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (store.hasPin()) "Change PIN & enable lock" else "Save PIN & enable lock") }

                if (message.isNotEmpty()) Text(message, color = if (message.startsWith("PIN saved")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)

                SwitchRow("App lock", lockEnabled, { enabled ->
                    if (enabled && !store.hasPin()) {
                        message = "Create a 4-digit PIN first"
                    } else {
                        lockEnabled = enabled
                        store.appLockEnabled = enabled
                        if (!enabled) {
                            biometricEnabled = false
                            store.biometricUnlockEnabled = false
                        }
                    }
                }, "Lock Pulse when you leave the app")

                SwitchRow("Fingerprint / face unlock", biometricEnabled, { enabled ->
                    when {
                        !lockEnabled -> message = "Enable app lock first"
                        !biometricAvailable -> message = "No compatible fingerprint/face biometric is enrolled on this device"
                        else -> {
                            biometricEnabled = enabled
                            store.biometricUnlockEnabled = enabled
                        }
                    }
                }, if (biometricAvailable) "Uses Android's secure biometric prompt" else "Biometric unlock is unavailable or not enrolled")

                Text("Your 4-digit PIN is stored as a salted hash, not as readable plain text.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SettingTile(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().height(128.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        tonalElevation = 2.dp
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, null, modifier = Modifier.size(28.dp))
            Column {
                Text(title, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit, supporting: String) {
    ListItem(
        headlineContent = { Text(text) },
        supportingContent = { Text(supporting) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!checked) }
    )
}

@Composable
internal fun EdgeLightingSettingsDialog(
    title: String, enabled: Boolean, onEnabled: (Boolean) -> Unit,
    color: Int, width: Float, intensity: Float, speed: Float, style: String,
    onStyle: (String) -> Unit, onColor: (Int) -> Unit, onWidth: (Float) -> Unit,
    onIntensity: (Float) -> Unit, onSpeed: (Float) -> Unit, note: String, onDismiss: () -> Unit
) {
    val colors = listOf(
        0xFF80D8FF.toInt(), 0xFF00E5FF.toInt(), 0xFF00FF95.toInt(), 0xFFFFFF00.toInt(),
        0xFFFF9800.toInt(), 0xFFFF1744.toInt(), 0xFFFF00D4.toInt(), 0xFF7C4DFF.toInt(), 0xFFFFFFFF.toInt()
    )
    val styles = listOf("Wave", "Bubble", "Multicolor", "Glow", "Glitter", "Heart", "Fireworks", "Eclipse", "Echo", "Spotlight", "Beat Flash")
    var red by remember(color) { mutableFloatStateOf(android.graphics.Color.red(color).toFloat()) }
    var green by remember(color) { mutableFloatStateOf(android.graphics.Color.green(color).toFloat()) }
    var blue by remember(color) { mutableFloatStateOf(android.graphics.Color.blue(color).toFloat()) }
    fun applyRgb() = onColor(android.graphics.Color.rgb(red.toInt(), green.toInt(), blue.toInt()))

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onDismiss) { Icon(Icons.Default.ArrowBack, "Back") }
                    Text(title, fontSize = 23.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Switch(enabled, onCheckedChange = onEnabled)
                }
                HorizontalDivider()
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Effect", fontWeight = FontWeight.Bold)
                    styles.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { name -> FilterChip(selected = style == name, onClick = { onStyle(name) }, label = { Text(name) }, modifier = Modifier.weight(1f)) }
                        }
                    }
                    Text("Color palette", fontWeight = FontWeight.Bold)
                    colors.chunked(5).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { c ->
                                Surface(
                                    Modifier.size(44.dp).clickable {
                                        red = android.graphics.Color.red(c).toFloat(); green = android.graphics.Color.green(c).toFloat(); blue = android.graphics.Color.blue(c).toFloat(); onColor(c)
                                    },
                                    shape = RoundedCornerShape(50), color = Color(c),
                                    border = if (c == color) androidx.compose.foundation.BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null
                                ) {}
                            }
                        }
                    }
                    Text("Make your own color", fontWeight = FontWeight.Bold)
                    Box(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp)).background(Color(android.graphics.Color.rgb(red.toInt(), green.toInt(), blue.toInt()))))
                    Text("Red ${red.toInt()}"); Slider(red, { red = it; applyRgb() }, valueRange = 0f..255f)
                    Text("Green ${green.toInt()}"); Slider(green, { green = it; applyRgb() }, valueRange = 0f..255f)
                    Text("Blue ${blue.toInt()}"); Slider(blue, { blue = it; applyRgb() }, valueRange = 0f..255f)
                    Text("Thickness ${width.toInt()}"); Slider(width, onWidth, valueRange = 3f..24f)
                    Text("Intensity ${(intensity * 100).toInt()}%"); Slider(intensity, onIntensity, valueRange = 0.25f..1f)
                    Text("Animation speed ${String.format("%.1f", speed)}×"); Slider(speed, onSpeed, valueRange = 0.5f..2f)
                    Text(note, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun SleepTimerDialog(store: AppStateStore, controller: MediaController?, onDismiss: () -> Unit) {
    var minutes by remember { mutableFloatStateOf(30f) }
    var fade by remember { mutableFloatStateOf(store.sleepFadeMinutes.toFloat()) }
    var trackEnd by remember { mutableStateOf(store.sleepStopAtTrackEnd) }
    val remaining = (store.sleepTimerEndMs - System.currentTimeMillis()).coerceAtLeast(0L)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { IconButton(onDismiss) { Icon(Icons.Default.ArrowBack, null) }; Text("Sleep Timer", fontSize = 24.sp, fontWeight = FontWeight.Bold) }
                if (remaining > 0) Text("Timer active • about ${remaining / 60000 + 1} min left", color = MaterialTheme.colorScheme.primary)
                Text("Timer ${minutes.toInt()} minutes"); Slider(minutes, { minutes = it }, valueRange = 5f..180f, steps = 34)
                Text("Fade-out ${fade.toInt()} minutes"); Slider(fade, { fade = it }, valueRange = 1f..5f, steps = 3)
                SwitchRow("Stop at end of current track", trackEnd, { trackEnd = it }, "Lets the current song finish instead of cutting it mid-track")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        store.sleepFadeMinutes = fade.toInt(); store.sleepStopAtTrackEnd = trackEnd
                        store.sleepTimerEndMs = System.currentTimeMillis() + minutes.toLong() * 60_000L
                        onDismiss()
                    }) { Text("Start") }
                    OutlinedButton(onClick = { store.sleepTimerEndMs = 0L; controller?.volume = 1f; onDismiss() }) { Text("Cancel timer") }
                }
                Text("When active, Pulse gradually reduces volume during the selected fade period. You can extend it from Pulse without restarting playback.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun PlaybackSpeedDialog(store: AppStateStore, controller: MediaController?, onDismiss: () -> Unit) {
    var speed by remember { mutableFloatStateOf(store.playbackSpeed) }
    val presets = listOf(.75f, 1f, 1.25f, 1.5f, 2f)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { IconButton(onDismiss) { Icon(Icons.Default.ArrowBack, null) }; Text("Playback Speed", fontSize = 24.sp, fontWeight = FontWeight.Bold) }
                Text("${String.format("%.2f", speed)}×", fontSize = 36.sp, fontWeight = FontWeight.Bold)
                Slider(speed, { speed = it; store.playbackSpeed = it; controller?.setPlaybackSpeed(it) }, valueRange = .5f..2f)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { p -> FilterChip(selected = kotlin.math.abs(speed - p) < .01f, onClick = { speed = p; store.playbackSpeed = p; controller?.setPlaybackSpeed(p) }, label = { Text("${p}×") }) }
                }
                Text("Pitch lock", fontWeight = FontWeight.Bold)
                Text("Media3/ExoPlayer uses time-stretching so normal speed changes preserve vocal pitch on supported Android audio paths.", style = MaterialTheme.typography.bodySmall)
                Text("A-B loop controls are available in Now Playing for practicing a specific section.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun EdgeLightingOverlay(
    controller: MediaController?, enabled: Boolean, color: Color,
    widthDp: Float, intensity: Float, speed: Float, style: String
) {
    var playing by remember { mutableStateOf(controller?.isPlaying == true) }
    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        controller?.addListener(listener)
        playing = controller?.isPlaying == true
        onDispose { controller?.removeListener(listener) }
    }
    if (!enabled || !playing) return

    val transition = rememberInfiniteTransition(label = "edgeLighting")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween((2600 / speed.coerceIn(.5f, 2f)).toInt(), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "edgePhase"
    )
    val pulse by transition.animateFloat(
        initialValue = .45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween((900 / speed.coerceIn(.5f, 2f)).toInt(), easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "edgePulse"
    )
    val density = androidx.compose.ui.platform.LocalDensity.current
    val strokePx = with(density) { widthDp.dp.toPx() }

    Canvas(Modifier.fillMaxSize()) {
        val inset = strokePx / 2f + 2f
        val left = inset
        val right = size.width - inset
        val top = inset
        val bottom = size.height - inset
        val alpha = (intensity * pulse).coerceIn(0f, 1f)
        val radius = 34.dp.toPx()

        fun border(a: Float, w: Float, c: Color = color) {
            drawRoundRect(
                color = c.copy(alpha = a.coerceIn(0f, 1f)),
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius),
                style = Stroke(width = w)
            )
        }
        fun pointOnPerimeter(t0: Float): androidx.compose.ui.geometry.Offset {
            val t = ((t0 % 1f) + 1f) % 1f
            val w = right - left
            val h = bottom - top
            val perimeter = 2f * (w + h)
            var d = t * perimeter
            return when {
                d < w -> androidx.compose.ui.geometry.Offset(left + d, top)
                d < w + h -> { d -= w; androidx.compose.ui.geometry.Offset(right, top + d) }
                d < 2f * w + h -> { d -= w + h; androidx.compose.ui.geometry.Offset(right - d, bottom) }
                else -> { d -= 2f * w + h; androidx.compose.ui.geometry.Offset(left, bottom - d) }
            }
        }
        fun heart(center: androidx.compose.ui.geometry.Offset, r: Float, c: Color) {
            val p = Path().apply {
                moveTo(center.x, center.y + r * .9f)
                cubicTo(center.x - r * 1.5f, center.y, center.x - r, center.y - r, center.x, center.y - r * .25f)
                cubicTo(center.x + r, center.y - r, center.x + r * 1.5f, center.y, center.x, center.y + r * .9f)
                close()
            }
            drawPath(p, c)
        }

        when (style) {
            "Wave" -> {
                border(alpha * .18f, strokePx * 2.2f)
                repeat(18) { i ->
                    val y = top + (bottom - top) * i / 17f
                    val offset = sin((i / 17f * 4f + phase * 2f) * PI.toFloat()) * strokePx * 1.5f
                    drawCircle(color.copy(alpha = alpha), strokePx * .48f, androidx.compose.ui.geometry.Offset(left + offset, y))
                    drawCircle(color.copy(alpha = alpha), strokePx * .48f, androidx.compose.ui.geometry.Offset(right - offset, bottom - (y - top)))
                }
            }
            "Bubble" -> {
                border(alpha * .12f, strokePx)
                repeat(14) { i ->
                    val t = (phase + i / 14f) % 1f
                    val y = bottom - t * (bottom - top)
                    val r = strokePx * (.45f + .35f * (1f + sin(i * 1.7f + phase * 8f)) / 2f)
                    val x = if (i % 2 == 0) left + strokePx else right - strokePx
                    drawCircle(color.copy(alpha = alpha * (.45f + .5f * t)), r, androidx.compose.ui.geometry.Offset(x, y), style = Stroke(width = max(1f, strokePx * .22f)))
                }
            }
            "Multicolor" -> {
                repeat(5) { i ->
                    val hue = ((phase * 360f) + i * 72f) % 360f
                    val c = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, .82f, 1f)))
                    border(alpha * (1f - i * .12f), strokePx * (1f + i * .18f), c)
                }
            }
            "Beat Flash" -> {
                val hit = if (pulse > .72f) 1f else .18f
                border(alpha * hit, strokePx * (1.15f + hit * .7f))
            }
            "Glow" -> {
                border(alpha * .12f, strokePx * 5f)
                border(alpha * .22f, strokePx * 3.2f)
                border(alpha, strokePx)
            }
            "Glitter" -> {
                border(alpha * .12f, strokePx)
                repeat(34) { i ->
                    val t = (phase * (1.2f + (i % 5) * .08f) + i * .071f) % 1f
                    val p = pointOnPerimeter(t)
                    val twinkle = (.25f + .75f * abs(sin((phase * 16f + i) * 2.2f))).coerceIn(0f, 1f)
                    val r = strokePx * (.18f + (i % 4) * .06f) * twinkle
                    drawCircle(color.copy(alpha = alpha * twinkle), max(1.2f, r), p)
                    if (i % 5 == 0) {
                        drawLine(color.copy(alpha = alpha * twinkle), p.copy(x = p.x - r * 2), p.copy(x = p.x + r * 2), strokeWidth = max(1f, strokePx * .12f))
                        drawLine(color.copy(alpha = alpha * twinkle), p.copy(y = p.y - r * 2), p.copy(y = p.y + r * 2), strokeWidth = max(1f, strokePx * .12f))
                    }
                }
            }
            "Heart" -> {
                border(alpha * .1f, strokePx)
                repeat(8) { i ->
                    val t = (phase + i / 8f) % 1f
                    val y = bottom - t * (bottom - top)
                    val x = if (i % 2 == 0) left + strokePx * 1.2f else right - strokePx * 1.2f
                    heart(androidx.compose.ui.geometry.Offset(x, y), strokePx * (.55f + .18f * pulse), color.copy(alpha = alpha))
                }
            }
            "Fireworks" -> {
                border(alpha * .08f, strokePx)
                repeat(5) { burst ->
                    val t = (phase * 1.4f + burst * .21f) % 1f
                    val center = pointOnPerimeter((burst * .19f + .08f) % 1f)
                    val life = 1f - abs(t * 2f - 1f)
                    repeat(8) { ray ->
                        val angle = ray * (PI.toFloat() / 4f)
                        val len = strokePx * (1.5f + 4.5f * life)
                        val end = androidx.compose.ui.geometry.Offset(center.x + cos(angle) * len, center.y + sin(angle) * len)
                        drawLine(color.copy(alpha = alpha * life), center, end, strokeWidth = max(1f, strokePx * .22f))
                        drawCircle(color.copy(alpha = alpha * life), strokePx * .22f, end)
                    }
                }
            }
            "Eclipse" -> {
                border(alpha * .1f, strokePx)
                repeat(18) { i ->
                    val trail = i / 18f
                    val p = pointOnPerimeter(phase - trail * .16f)
                    val a = alpha * (1f - trail) * .95f
                    drawCircle(color.copy(alpha = a), strokePx * (1.15f - trail * .55f), p)
                }
            }
            "Echo" -> {
                repeat(4) { i ->
                    val extra = strokePx * i * 1.25f
                    drawRoundRect(
                        color = color.copy(alpha = alpha * (.75f / (i + 1))),
                        topLeft = androidx.compose.ui.geometry.Offset(inset + extra / 2f, inset + extra / 2f),
                        size = androidx.compose.ui.geometry.Size(size.width - inset * 2 - extra, size.height - inset * 2 - extra),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius),
                        style = Stroke(width = strokePx * (.8f + i * .55f))
                    )
                }
            }
            "Spotlight" -> {
                border(alpha * .08f, strokePx)
                repeat(2) { side ->
                    val t = if (side == 0) phase else (phase + .5f) % 1f
                    val p = pointOnPerimeter(t)
                    drawCircle(color.copy(alpha = alpha * .18f), strokePx * 4.2f, p)
                    drawCircle(color.copy(alpha = alpha * .42f), strokePx * 2.4f, p)
                    drawCircle(color.copy(alpha = alpha), strokePx * .95f, p)
                }
            }
            else -> border(alpha, strokePx)
        }
    }
}
@Composable
private fun MiniPlayer(controller: MediaController?, songs: List<Song>, minimalist: Boolean, onExpand: () -> Unit) {
    var title by remember { mutableStateOf("Nothing playing") }
    var playing by remember { mutableStateOf(false) }
    var mediaId by remember { mutableStateOf(controller?.currentMediaItem?.mediaId.orEmpty()) }
    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                title = mediaMetadata.title?.toString() ?: "Nothing playing"
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                mediaId = mediaItem?.mediaId.orEmpty()
                title = mediaItem?.mediaMetadata?.title?.toString()
                    ?: controller?.mediaMetadata?.title?.toString()
                    ?: "Nothing playing"
            }
        }
        controller?.addListener(listener)
        title = controller?.mediaMetadata?.title?.toString() ?: "Nothing playing"
        playing = controller?.isPlaying == true
        mediaId = controller?.currentMediaItem?.mediaId.orEmpty()
        onDispose { controller?.removeListener(listener) }
    }
    Surface(Modifier.fillMaxWidth().height(68.dp).clickable(onClick = onExpand), tonalElevation = if (minimalist) 0.dp else 6.dp) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            val currentSong = songs.firstOrNull { it.id.toString() == mediaId }
            if (currentSong != null) {
                SongArtwork(currentSong, Modifier.size(48.dp), cornerRadius = if (minimalist) 4 else 14)
            } else {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(if (minimalist) 4.dp else 14.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) { Icon(Icons.Default.MusicNote, null) }
            }
            Text(title, Modifier.padding(horizontal = 12.dp).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ controller?.seekToPreviousMediaItem() }) { Icon(Icons.Default.SkipPrevious, null) }
            IconButton({ if (playing) controller?.pause() else controller?.play() }) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null) }
            IconButton({ controller?.seekToNextMediaItem() }) { Icon(Icons.Default.SkipNext, null) }
        }
    }
}

@Composable
private fun NowPlayingScreen(
    controller: MediaController?, songs: List<Song>, store: AppStateStore, stateVersion: Int,
    onStateChange: () -> Unit, onDeleteSong: (Song) -> Unit, onCollapse: () -> Unit
) {
    stateVersion.hashCode()
    var title by remember { mutableStateOf(controller?.mediaMetadata?.title?.toString() ?: "Nothing playing") }
    var artist by remember { mutableStateOf(controller?.mediaMetadata?.artist?.toString() ?: "") }
    var album by remember { mutableStateOf(controller?.mediaMetadata?.albumTitle?.toString() ?: "") }
    var mediaId by remember { mutableStateOf(controller?.currentMediaItem?.mediaId.orEmpty()) }
    var playing by remember { mutableStateOf(controller?.isPlaying == true) }
    var pos by remember { mutableLongStateOf(controller?.currentPosition ?: 0L) }
    var dur by remember { mutableLongStateOf((controller?.duration ?: 0L).coerceAtLeast(0L)) }
    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var lyrics by remember { mutableStateOf<String?>(null) }
    var lyricsLoading by remember { mutableStateOf(false) }
    var playbackMode by remember { mutableStateOf(PlaybackMode.NORMAL) }
    var loopA by remember { mutableStateOf<Long?>(null) }
    var loopB by remember { mutableStateOf<Long?>(null) }
    var currentSpeed by remember { mutableFloatStateOf(store.playbackSpeed) }
    val liked = mediaId.toLongOrNull()?.let { store.likedIds().contains(it) } == true

    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onMediaMetadataChanged(m: MediaMetadata) { title = m.title?.toString() ?: "Nothing playing"; artist = m.artist?.toString() ?: ""; album = m.albumTitle?.toString() ?: "" }
            override fun onIsPlayingChanged(v: Boolean) { playing = v }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) { mediaId = item?.mediaId.orEmpty() }
        }
        controller?.addListener(listener)
        onDispose { controller?.removeListener(listener) }
    }
    LaunchedEffect(controller, playing) {
        while (true) {
            pos = controller?.currentPosition ?: 0
            dur = (controller?.duration ?: 0).coerceAtLeast(0)
            delay(250)
        }
    }

    LaunchedEffect(controller, loopA, loopB, playing) {
        while (true) {
            val a = loopA; val b = loopB
            if (playing && a != null && b != null && b > a && (controller?.currentPosition ?: 0L) >= b) controller?.seekTo(a)
            delay(80)
        }
    }

    LaunchedEffect(mediaId, title, artist) {
        lyrics = null
        if (title != "Nothing playing") {
            lyricsLoading = true
            lyrics = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                LyricsRepository.fetch(title, artist, album, (dur / 1000).coerceAtLeast(0))
            }
            lyricsLoading = false
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .padding(bottom = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onCollapse) { Icon(Icons.Default.KeyboardArrowDown, null) }
                Text("Now Playing", Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Bold)
                val deleteCurrent = songs.firstOrNull { it.id.toString() == mediaId }
                if (deleteCurrent != null) {
                    IconButton({ onDeleteSong(deleteCurrent) }) { Icon(Icons.Default.DeleteForever, contentDescription = "Delete song permanently") }
                }
                IconButton({ mediaId.toLongOrNull()?.let { store.addToQuickQueue(it); onStateChange() } }) { Icon(Icons.Default.PlaylistAdd, null) }
            }
            Spacer(Modifier.height(20.dp))
            Box(
                Modifier
                    .fillMaxWidth(0.78f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(34.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .pointerInput(store.gestureControlsEnabled) { if (store.gestureControlsEnabled) detectHorizontalDragGestures { _, amount -> if (amount > 35) controller?.seekToPreviousMediaItem() else if (amount < -35) controller?.seekToNextMediaItem() } }
                    .pointerInput(store.gestureControlsEnabled) { if (store.gestureControlsEnabled) detectVerticalDragGestures { _, amount -> if (amount > 40) onCollapse() } }
                    .pointerInput(store.gestureControlsEnabled, dur) {
                        if (store.gestureControlsEnabled) detectTapGestures(onDoubleTap = { offset ->
                            val now = controller?.currentPosition ?: 0L
                            val delta = if (offset.x < size.width / 2f) -15_000L else 15_000L
                            controller?.seekTo((now + delta).coerceIn(0L, dur.coerceAtLeast(0L)))
                        })
                    },
                contentAlignment = Alignment.Center
            ) {
                val currentSong = songs.firstOrNull { it.id.toString() == mediaId }
                if (currentSong != null) {
                    SongArtwork(currentSong, Modifier.fillMaxSize(), cornerRadius = 34)
                } else {
                    Icon(Icons.Default.MusicNote, null, Modifier.size(110.dp))
                }
            }
            ImmersiveNowPlayingExtras(controller, store, playing, pos, title)
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ mediaId.toLongOrNull()?.let { store.toggleLiked(it); onStateChange() } }) { Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null) }
            }
            ProWaveformScrubber(
                positionMs = pos,
                durationMs = dur,
                mediaSeed = mediaId.hashCode(),
                initialZoom = store.waveformZoom,
                loopA = loopA,
                loopB = loopB,
                onZoomChanged = { store.waveformZoom = it },
                onSeek = { controller?.seekTo(it) },
                onSetLoopA = { loopA = it },
                onSetLoopB = { loopB = it }
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(formatMs(pos)); Text(formatMs(dur)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { loopA = controller?.currentPosition }, label = { Text(if (loopA == null) "Set A" else "A ${formatMs(loopA!!)}") }, modifier = Modifier.weight(1f))
                AssistChip(onClick = { loopB = controller?.currentPosition }, label = { Text(if (loopB == null) "Set B" else "B ${formatMs(loopB!!)}") }, modifier = Modifier.weight(1f))
                AssistChip(onClick = { loopA = null; loopB = null }, label = { Text("Clear A-B") }, modifier = Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Speed, null)
                Spacer(Modifier.width(8.dp))
                Text("${String.format("%.2f", currentSpeed)}×", modifier = Modifier.width(58.dp))
                Slider(currentSpeed, { currentSpeed = it; store.playbackSpeed = it; controller?.setPlaybackSpeed(it) }, valueRange = .5f..2f, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                IconButton({
                    playbackMode = if (playbackMode == PlaybackMode.SHUFFLE) PlaybackMode.NORMAL else PlaybackMode.SHUFFLE
                    applyPlaybackMode(controller, songs, playbackMode, mediaId)
                }) { Icon(Icons.Default.Shuffle, null, tint = if (playbackMode == PlaybackMode.SHUFFLE) MaterialTheme.colorScheme.primary else LocalContentColor.current) }
                IconButton({ controller?.seekToPreviousMediaItem() }) { Icon(Icons.Default.SkipPrevious, null, Modifier.size(36.dp)) }
                FloatingActionButton({ if (playing) controller?.pause() else controller?.play() }) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, Modifier.size(36.dp)) }
                IconButton({ controller?.seekToNextMediaItem() }) { Icon(Icons.Default.SkipNext, null, Modifier.size(36.dp)) }
                IconButton({
                    playbackMode = when (playbackMode) {
                        PlaybackMode.REPEAT_ALL -> PlaybackMode.REPEAT_ONE
                        PlaybackMode.REPEAT_ONE -> PlaybackMode.NORMAL
                        else -> PlaybackMode.REPEAT_ALL
                    }
                    applyPlaybackMode(controller, songs, playbackMode, mediaId)
                }) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Repeat, null, tint = if (playbackMode == PlaybackMode.REPEAT_ALL || playbackMode == PlaybackMode.REPEAT_ONE) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                        if (playbackMode == PlaybackMode.REPEAT_ONE) Text("1", fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = playbackMode == PlaybackMode.SHUFFLE, onClick = { playbackMode = if (playbackMode == PlaybackMode.SHUFFLE) PlaybackMode.NORMAL else PlaybackMode.SHUFFLE; applyPlaybackMode(controller, songs, playbackMode, mediaId) }, label = { Text("Shuffle") })
                FilterChip(selected = playbackMode == PlaybackMode.REPEAT_ALL, onClick = { playbackMode = if (playbackMode == PlaybackMode.REPEAT_ALL) PlaybackMode.NORMAL else PlaybackMode.REPEAT_ALL; applyPlaybackMode(controller, songs, playbackMode, mediaId) }, label = { Text("Repeat") })
                FilterChip(selected = playbackMode == PlaybackMode.REPEAT_ONE, onClick = { playbackMode = if (playbackMode == PlaybackMode.REPEAT_ONE) PlaybackMode.NORMAL else PlaybackMode.REPEAT_ONE; applyPlaybackMode(controller, songs, playbackMode, mediaId) }, label = { Text("Repeat 1") })
                FilterChip(selected = playbackMode == PlaybackMode.ODD, onClick = { playbackMode = if (playbackMode == PlaybackMode.ODD) PlaybackMode.NORMAL else PlaybackMode.ODD; applyPlaybackMode(controller, songs, playbackMode, mediaId) }, label = { Text("Odd tracks") })
                FilterChip(selected = playbackMode == PlaybackMode.EVEN, onClick = { playbackMode = if (playbackMode == PlaybackMode.EVEN) PlaybackMode.NORMAL else PlaybackMode.EVEN; applyPlaybackMode(controller, songs, playbackMode, mediaId) }, label = { Text("Even tracks") })
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = showQueue, onClick = { showQueue = !showQueue; if (showQueue) showLyrics = false }, label = { Text("Queue") }, modifier = Modifier.weight(1f))
                FilterChip(selected = showLyrics, onClick = { showLyrics = true; showQueue = false }, label = { Text("Lyrics") }, modifier = Modifier.weight(1f))
            }
            if (showQueue) {
                Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Upcoming • ${controller?.mediaItemCount ?: 0} tracks", fontWeight = FontWeight.Medium)
                        val current = controller?.currentMediaItemIndex ?: 0
                        val queueTitles = (current until minOf((controller?.mediaItemCount ?: 0), current + 6)).mapNotNull { idx -> controller?.getMediaItemAt(idx)?.mediaMetadata?.title?.toString() }
                        queueTitles.forEach { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            if (showLyrics) {
                FullLyricsWindow(
                    title = title,
                    artist = artist,
                    lyrics = lyrics,
                    loading = lyricsLoading,
                    mediaId = mediaId.toLongOrNull(),
                    positionMs = pos,
                    store = store,
                    onClose = { showLyrics = false }
                )
            }
        }
    }
}

@Composable
private fun FullLyricsWindow(
    title: String,
    artist: String,
    lyrics: String?,
    loading: Boolean,
    mediaId: Long?,
    positionMs: Long,
    store: AppStateStore,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val online = remember { mutableStateOf(isInternetAvailable(context)) }
    var localLrc by remember(mediaId) { mutableStateOf(mediaId?.let { AutoLyricsManager.cached(context, it) }) }
    LaunchedEffect(mediaId, lyrics) {
        if (mediaId != null && localLrc == null && !lyrics.isNullOrBlank()) {
            // Current-track online lookup also becomes immediately available offline.
            runCatching {
                val dir = java.io.File(context.filesDir, "offline_lyrics").apply { mkdirs() }
                java.io.File(dir, "$mediaId.lrc").writeText(lyrics)
            }
            localLrc = AutoLyricsManager.cached(context, mediaId)
        }
    }
    LaunchedEffect(Unit) { online.value = isInternetAvailable(context) }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                    Column(Modifier.weight(1f)) {
                        Text("Lyrics", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        if (artist.isNotBlank()) Text(artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider()
                Text(
                    if (localLrc != null) "Offline lyrics ready" else "Pulse searches and caches lyrics automatically",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val sourceLyrics = localLrc ?: lyrics
                    val timed = remember(sourceLyrics) { parseLrc(sourceLyrics.orEmpty()) }
                    val cleanedLyrics = sourceLyrics?.let { LyricsRepository.withoutTimings(it) }.orEmpty()
                    val displayText = when {
                        loading && localLrc == null -> "Finding lyrics…"
                        localLrc == null && !online.value -> "No internet connection and this song has not been cached yet. Connect once and Pulse will save matched lyrics automatically."
                        cleanedLyrics.isBlank() -> "Lyrics were not found for this song. Pulse will retry during the next library lyrics scan."
                        else -> cleanedLyrics
                    }
                    if (timed.isNotEmpty()) {
                        TimedLyricsView(timed, positionMs + store.lyricSyncOffsetMs)
                    } else Text(
                        displayText,
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 20.sp,
                        lineHeight = 32.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(Modifier.height(40.dp))
                }
            }
        }
    }
}



private data class LrcLine(val timeMs: Long, val text: String)

private fun parseLrc(text: String): List<LrcLine> {
    val regex = Regex("\\[(\\d{1,2}):(\\d{2})(?:[\\.:](\\d{1,3}))?]\\s*(.*)")
    return text.lineSequence().mapNotNull { line ->
        val m = regex.find(line) ?: return@mapNotNull null
        val min = m.groupValues[1].toLongOrNull() ?: return@mapNotNull null
        val sec = m.groupValues[2].toLongOrNull() ?: return@mapNotNull null
        val frac = m.groupValues[3]
        val ms = when (frac.length) { 1 -> frac.toLongOrNull()?.times(100); 2 -> frac.toLongOrNull()?.times(10); 3 -> frac.toLongOrNull(); else -> 0L } ?: 0L
        LrcLine(min * 60_000L + sec * 1000L + ms, m.groupValues[4].trim())
    }.sortedBy { it.timeMs }.toList()
}

@Composable
private fun TimedLyricsView(lines: List<LrcLine>, positionMs: Long) {
    val current = lines.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
    val start = (current - 3).coerceAtLeast(0)
    val end = (current + 4).coerceAtMost(lines.size)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("OFFLINE SYNCED LRC", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        lines.subList(start, end).forEachIndexed { offset, line ->
            val index = start + offset
            Text(
                line.text.ifBlank { "♪" },
                modifier = Modifier.fillMaxWidth(),
                fontSize = if (index == current) 25.sp else 18.sp,
                lineHeight = if (index == current) 34.sp else 27.sp,
                fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal,
                color = if (index == current) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .55f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

private enum class PlaybackMode { NORMAL, SHUFFLE, REPEAT_ALL, REPEAT_ONE, ODD, EVEN }

private fun applyPlaybackMode(controller: MediaController?, allSongs: List<Song>, mode: PlaybackMode, currentMediaId: String) {
    if (controller == null) return
    controller.shuffleModeEnabled = mode == PlaybackMode.SHUFFLE
    controller.repeatMode = when (mode) {
        PlaybackMode.REPEAT_ALL -> Player.REPEAT_MODE_ALL
        PlaybackMode.REPEAT_ONE -> Player.REPEAT_MODE_ONE
        else -> Player.REPEAT_MODE_OFF
    }

    if (mode == PlaybackMode.ODD || mode == PlaybackMode.EVEN || mode == PlaybackMode.NORMAL) {
        val filtered = when (mode) {
            PlaybackMode.ODD -> allSongs.filterIndexed { index, _ -> index % 2 == 0 }   // 1,3,5...
            PlaybackMode.EVEN -> allSongs.filterIndexed { index, _ -> index % 2 == 1 } // 2,4,6...
            else -> allSongs
        }
        if (filtered.isEmpty()) return
        val wasPlaying = controller.isPlaying
        val currentPosition = controller.currentPosition.coerceAtLeast(0L)
        val currentId = currentMediaId.toLongOrNull()
        val targetIndex = filtered.indexOfFirst { it.id == currentId }.let { if (it >= 0) it else 0 }
        val items = filtered.map { song ->
            MediaItem.Builder()
                .setUri(song.uri)
                .setMediaId(song.id.toString())
                .setMediaMetadata(mediaMetadataFor(song))
                .build()
        }
        controller.setMediaItems(items, targetIndex, if (targetIndex >= 0 && filtered.getOrNull(targetIndex)?.id == currentId) currentPosition else 0L)
        controller.prepare()
        if (wasPlaying) controller.play()
    }
}

private fun playSong(song: Song, all: List<Song>, controller: MediaController?) {
    val index = all.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
    val items = all.map { s ->
        MediaItem.Builder().setUri(s.uri).setMediaId(s.id.toString())
            .setMediaMetadata(mediaMetadataFor(s))
            .build()
    }
    controller?.setMediaItems(items, index, 0L)
    controller?.prepare()
    controller?.play()
}

private fun idsToSongs(ids: List<Long>, songs: List<Song>): List<Song> {
    val map = songs.associateBy { it.id }
    return ids.mapNotNull { map[it] }
}

private fun smartMix(songs: List<Song>, seed: Int): List<Song> {
    if (songs.isEmpty()) return emptyList()
    val selected = songs.filterIndexed { index, _ -> (index + seed) % 4 == 0 }
    return if (selected.isNotEmpty()) selected else songs.take(20)
}


@Composable
private fun SongArtwork(song: Song, modifier: Modifier = Modifier, cornerRadius: Int = 18) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = song.id, key2 = song.albumId) {
        value = withContext(Dispatchers.IO) { loadSongArtwork(context, song) }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "Album artwork for ${song.title}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(Icons.Default.MusicNote, null, Modifier.fillMaxSize(0.42f))
        }
    }
}

private fun albumArtworkUri(song: Song): Uri? =
    if (song.albumId >= 0L) Uri.parse("content://media/external/audio/albumart/${song.albumId}") else null

private fun loadSongArtwork(context: Context, song: Song): Bitmap? {
    // 1) Prefer artwork embedded in THIS audio file. Album-level MediaStore art can be
    // shared by many tracks (and some OEMs attach the wrong album id), which caused
    // different songs to show the same cover in Pulse.
    runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(song.uri))
            retriever.embeddedPicture?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } finally {
            retriever.release()
        }
    }.getOrNull()?.let { return it }

    // 2) Fall back to Android/MediaStore album artwork only when this file has no
    // embedded picture. Songs from the same real album may correctly share this art.
    albumArtworkUri(song)?.let { uri ->
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()?.let { return it }
    }

    return null
}

private fun mediaMetadataFor(song: Song): MediaMetadata {
    val builder = MediaMetadata.Builder()
        .setTitle(song.title)
        .setArtist(song.artist)
        .setAlbumTitle(song.album)
    albumArtworkUri(song)?.let { builder.setArtworkUri(it) }
    return builder.build()
}

private fun openAudioEffects(context: Context) {
    val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Your device does not provide a system equalizer panel", Toast.LENGTH_LONG).show()
    }
}

private fun isInternetAvailable(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}


@Composable
private fun ProWaveformScrubber(
    positionMs: Long,
    durationMs: Long,
    mediaSeed: Int,
    initialZoom: Float,
    loopA: Long?,
    loopB: Long?,
    onZoomChanged: (Float) -> Unit,
    onSeek: (Long) -> Unit,
    onSetLoopA: (Long) -> Unit,
    onSetLoopB: (Long) -> Unit
) {
    var zoom by remember(mediaSeed) { mutableFloatStateOf(initialZoom.coerceIn(1f, 6f)) }
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val accent = MaterialTheme.colorScheme.primary
    val inactive = Color.White.copy(alpha = .22f)
    val bars = remember(mediaSeed, zoom) {
        val count = (88 * zoom).toInt().coerceIn(88, 360)
        List(count) { i ->
            val x = (i + 1) * 12.9898 + mediaSeed * .001
            (.18f + .82f * kotlin.math.abs(kotlin.math.sin(x) * kotlin.math.cos(x * .37))).toFloat()
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Pro waveform • pinch to zoom • tap/drag to seek", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .72f))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(84.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = .04f))
                .pointerInput(durationMs) {
                    detectTapGestures(
                        onTap = { offset ->
                            if (durationMs > 0L) onSeek(((offset.x / size.width).coerceIn(0f, 1f) * durationMs).toLong())
                        },
                        onDoubleTap = { offset ->
                            if (durationMs > 0L) {
                                val at = ((offset.x / size.width).coerceIn(0f, 1f) * durationMs).toLong()
                                if (loopA == null || (loopB != null && loopA < loopB)) onSetLoopA(at) else onSetLoopB(at)
                            }
                        }
                    )
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures { change, _ ->
                        if (durationMs > 0L) onSeek(((change.position.x / size.width).coerceIn(0f, 1f) * durationMs).toLong())
                    }
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, gestureZoom, _ ->
                        zoom = (zoom * gestureZoom).coerceIn(1f, 6f)
                        onZoomChanged(zoom)
                    }
                }
        ) {
            val gap = 2.dp.toPx()
            val w = (size.width - gap * (bars.size - 1)).coerceAtLeast(size.width) / bars.size
            val center = size.height / 2f
            bars.forEachIndexed { i, amp ->
                val x = i * (w + gap)
                val h = (size.height * .82f * amp).coerceAtLeast(2.dp.toPx())
                val p = i.toFloat() / (bars.size - 1).coerceAtLeast(1)
                drawRoundRect(
                    color = if (p <= progress) accent else inactive,
                    topLeft = androidx.compose.ui.geometry.Offset(x, center - h / 2f),
                    size = androidx.compose.ui.geometry.Size(w.coerceAtLeast(1.dp.toPx()), h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
                )
            }
            fun marker(ms: Long?, color: Color) {
                if (ms == null || durationMs <= 0L) return
                val x = (ms.toFloat() / durationMs).coerceIn(0f, 1f) * size.width
                drawLine(color, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), strokeWidth = 2.dp.toPx())
            }
            marker(loopA, Color(0xFF4CAF50)); marker(loopB, Color(0xFFFF9800))
        }
        Text("Zoom ${String.format("%.1f", zoom)}× • double-tap waveform to set A/B markers", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .6f))
    }
}

@Composable
private fun AdvancedLabDialog(store: AppStateStore, controller: MediaController?, onDismiss: () -> Unit) {
    var tempoMatch by remember { mutableStateOf(store.djTempoMatchEnabled) }
    var curve by remember { mutableStateOf(store.djCrossfadeCurve) }
    var pitch by remember { mutableFloatStateOf(store.pitchBend) }
    var gestures by remember { mutableStateOf(store.gestureControlsEnabled) }
    var lrc by remember { mutableStateOf(store.offlineLrcEnabled) }
    var lyricOffset by remember { mutableFloatStateOf(store.lyricSyncOffsetMs.toFloat()) }
    var visualizer by remember { mutableStateOf(store.reactiveVisualizerEnabled) }
    var visualStyle by remember { mutableStateOf(store.visualizerStyle) }
    var theme by remember { mutableStateOf(store.cyberTheme) }
    var glyph by remember { mutableStateOf(store.glyphSyncEnabled) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onDismiss) { Icon(Icons.Default.ArrowBack, null) }
                    Column {
                        Text("Pulse Pro Tools", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text("v2.9 advanced playback, visuals and local tools", style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider()
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text("DJ Transition Suite", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    SwitchRow("Tempo-match assist", tempoMatch, { tempoMatch = it; store.djTempoMatchEnabled = it }, "Keeps your selected playback speed ready for transition practice")
                    Text("Crossfade curve", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Linear", "Logarithmic").forEach { name ->
                            FilterChip(selected = curve == name, onClick = { curve = name; store.djCrossfadeCurve = name }, label = { Text(name) })
                        }
                    }
                    Text("Pitch bend ${String.format("%+.1f", pitch * 100)}%")
                    Slider(pitch, { pitch = it; store.pitchBend = it }, valueRange = -0.08f..0.08f)
                    Text("True two-deck beat-grid mixing needs a dual-player audio engine; these controls are saved as the v2.9 transition workspace.", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .65f))

                    HorizontalDivider()
                    Text("Reactive Visual Lab", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    SwitchRow("3D/reactive visualizer", visualizer, { visualizer = it; store.reactiveVisualizerEnabled = it }, "Enables the interactive visualizer workspace")
                    Text("Visualizer style", fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("Oscilloscope", "Particles", "Tunnel")) { name ->
                            FilterChip(selected = visualStyle == name, onClick = { visualStyle = name; store.visualizerStyle = name }, label = { Text(name) })
                        }
                    }
                    Text("Interface theme", fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("Pulse Black", "Glass", "Cyber Neon", "Retro HUD", "Vinyl")) { name ->
                            FilterChip(selected = theme == name, onClick = { theme = name; store.cyberTheme = name }, label = { Text(name) })
                        }
                    }
                    SwitchRow("Back/glyph light sync", glyph, { glyph = it; store.glyphSyncEnabled = it }, "Uses device/vendor lighting only when that phone exposes a supported API; otherwise Pulse edge lighting remains the fallback")

                    HorizontalDivider()
                    Text("Lyrics & Gesture Canvas", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    SwitchRow("Offline LRC mode", lrc, { lrc = it; store.offlineLrcEnabled = it }, "Prepared for local time-synced .lrc files and manual timing offset")
                    Text("Lyric sync offset ${lyricOffset.toInt()} ms")
                    Slider(lyricOffset, { lyricOffset = it; store.lyricSyncOffsetMs = it.toLong() }, valueRange = -10_000f..10_000f)
                    SwitchRow("Gesture control canvas", gestures, { gestures = it; store.gestureControlsEnabled = it }, "Keeps swipe/touch controls enabled on Now Playing")

                    HorizontalDivider()
                    Text("Metadata Studio", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Pulse v2.9 includes the metadata workspace entry point. Android scoped-storage confirmation is required before writing file names/artwork/tags to shared music files.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = {
                        Unit
                    }, modifier = Modifier.fillMaxWidth()) { Text("Metadata studio info") }
                }
            }
        }
    }
}

private fun formatMs(ms: Long): String {
    val total = ms.coerceAtLeast(0) / 1000
    return "%d:%02d".format(total / 60, total % 60)
}

@Composable
internal fun PulseEqualizerDialog(store: AppStateStore, onDismiss: () -> Unit) {
    var eqEnabled by remember { mutableStateOf(store.eqEnabled) }
    var bands by remember { mutableStateOf(store.eqBands) }
    var preset by remember { mutableStateOf(store.eqPreset) }
    var bassEnabled by remember { mutableStateOf(store.bassEnabled) }
    var bassStrength by remember { mutableFloatStateOf(store.bassStrength) }
    var virtualizerEnabled by remember { mutableStateOf(store.virtualizerEnabled) }
    var virtualizerStrength by remember { mutableFloatStateOf(store.virtualizerStrength) }

    val capabilities = AudioEffectEngine.capabilities()
    val bandLabels = listOf("31 Hz", "62 Hz", "125 Hz", "250 Hz", "500 Hz", "1 kHz", "2 kHz", "4 kHz", "8 kHz", "16 kHz")
    val presets = linkedMapOf(
        "Flat" to List(10) { 0f },
        "Bass Boost" to listOf(.8f,.7f,.55f,.35f,.15f,0f,0f,.05f,.1f,.12f),
        "Hip-Hop" to listOf(.7f,.65f,.45f,.2f,0f,-.05f,.1f,.28f,.4f,.48f),
        "Rock" to listOf(.5f,.4f,.2f,0f,-.12f,-.05f,.18f,.34f,.5f,.58f),
        "Classical" to listOf(.12f,.08f,0f,-.05f,0f,.12f,.24f,.34f,.44f,.5f),
        "Vocal" to listOf(-.18f,-.12f,-.05f,.06f,.22f,.42f,.5f,.36f,.18f,.05f),
        "Electronic" to listOf(.65f,.55f,.3f,.05f,-.08f,0f,.18f,.35f,.55f,.68f)
    )

    fun saveBands(newBands: List<Float>, newPreset: String = "Custom") {
        bands = newBands
        preset = newPreset
        store.eqBands = newBands
        store.eqPreset = newPreset
        newBands.forEachIndexed { i, v -> AudioEffectEngine.setLogicalBand(i, v) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                    Column {
                        Text("Pulse Pro Equalizer", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("10-band EQ • Bass Boost • Virtualizer", style = MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider()
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Equalizer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(if (capabilities.first) "Connected to current Pulse audio session" else "Play a song first / effect may be unsupported", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = eqEnabled, onCheckedChange = {
                            eqEnabled = it; store.eqEnabled = it; AudioEffectEngine.setEqEnabled(it)
                        })
                    }
                    Text("Preset: $preset", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(presets.keys.toList()) { name ->
                            FilterChip(selected = preset == name, onClick = { saveBands(presets.getValue(name), name) }, label = { Text(name) })
                        }
                    }
                    bandLabels.forEachIndexed { index, label ->
                        val value = bands.getOrElse(index) { 0f }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, modifier = Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall)
                            Slider(
                                value = value,
                                onValueChange = { newValue ->
                                    val updated = bands.toMutableList().also { it[index] = newValue }
                                    saveBands(updated)
                                },
                                valueRange = -1f..1f,
                                modifier = Modifier.weight(1f),
                                enabled = eqEnabled
                            )
                            Text(String.format("%+.0f", value * 10f), modifier = Modifier.width(36.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Bass Boost", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(if (capabilities.second) "Hardware effect available" else "Play a song first / device dependent", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = bassEnabled, onCheckedChange = {
                            bassEnabled = it; store.bassEnabled = it; AudioEffectEngine.setBassEnabled(it)
                        })
                    }
                    Slider(value = bassStrength, onValueChange = {
                        bassStrength = it; store.bassStrength = it; AudioEffectEngine.setBassStrength(it)
                    }, valueRange = 0f..1f, enabled = bassEnabled)
                    Text("Bass strength ${(bassStrength * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Virtualizer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(if (capabilities.third) "Hardware effect available" else "Play a song first / device dependent", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = virtualizerEnabled, onCheckedChange = {
                            virtualizerEnabled = it; store.virtualizerEnabled = it; AudioEffectEngine.setVirtualizerEnabled(it)
                        })
                    }
                    Slider(value = virtualizerStrength, onValueChange = {
                        virtualizerStrength = it; store.virtualizerStrength = it; AudioEffectEngine.setVirtualizerStrength(it)
                    }, valueRange = 0f..1f, enabled = virtualizerEnabled)
                    Text("Virtualizer ${(virtualizerStrength * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)

                    OutlinedButton(onClick = {
                        eqEnabled = true; store.eqEnabled = true
                        bassEnabled = false; store.bassEnabled = false
                        virtualizerEnabled = false; store.virtualizerEnabled = false
                        bassStrength = 0.5f; store.bassStrength = 0.5f
                        virtualizerStrength = 0.35f; store.virtualizerStrength = 0.35f
                        AudioEffectEngine.setEqEnabled(true)
                        AudioEffectEngine.setBassEnabled(false)
                        AudioEffectEngine.setVirtualizerEnabled(false)
                        saveBands(presets.getValue("Flat"), "Flat")
                    }, modifier = Modifier.fillMaxWidth()) { Text("Reset to Flat") }
                }
            }
        }
    }
}
