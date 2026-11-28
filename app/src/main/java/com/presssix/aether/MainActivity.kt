package com.presssix.aether

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Snowing
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

private const val TELEGRAM_URL = "https://t.me/presssix"
private const val FREE_LIMIT = 50

private data class IncomingShare(val uri: Uri?, val text: String?, val mime: String)

class MainActivity : ComponentActivity() {
    private var pendingShare by mutableStateOf<IncomingShare?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        setContent {
            AetherRoot(
                incoming = pendingShare,
                onIncomingConsumed = { pendingShare = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            @Suppress("DEPRECATION")
            val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            pendingShare = IncomingShare(uri, text, intent.type.orEmpty())
        }
    }
}

private enum class MainTab(val label: String) {
    Library("Library"), Effects("Effects"), Settings("Settings"), Support("Support")
}

private enum class WeatherMode(val label: String) {
    Off("Off"), Rain("Rain"), Snow("Snow")
}

@Composable
private fun AetherRoot(incoming: IncomingShare?, onIncomingConsumed: () -> Unit) {
    val context = LocalContext.current
    val isPro = BuildConfig.IS_PRO
    var darkMode by remember { mutableStateOf(AetherStorage.getBoolean(context, "dark", true)) }
    var tab by remember { mutableStateOf(MainTab.Library) }
    var tracks by remember { mutableStateOf(AetherStorage.loadTracks(context)) }
    var backgroundUri by remember { mutableStateOf(AetherStorage.getSetting(context, "background_uri", "").ifBlank { null }) }
    var backgroundType by remember { mutableStateOf(AetherStorage.getSetting(context, "background_type", "image")) }
    var weather by remember { mutableStateOf(WeatherMode.valueOf(AetherStorage.getSetting(context, "weather", "Off"))) }
    var intensity by remember { mutableFloatStateOf(AetherStorage.getFloat(context, "intensity", 42f)) }
    var speed by remember { mutableFloatStateOf(AetherStorage.getFloat(context, "speed", 1f)) }
    var showUpgrade by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var playingId by remember { mutableStateOf<String?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    val scope = rememberCoroutineScope()

    fun saveLibrary(next: List<AetherTrack>) {
        tracks = next
        AetherStorage.saveTracks(context, next)
    }

    fun importUri(uri: Uri, forcedMime: String? = null) {
        val songCount = tracks.count { it.isAudio }
        if (!isPro && songCount >= FREE_LIMIT) {
            showUpgrade = true
            notice = "Your free library has reached 50 saved songs."
            return
        }
        if (busy) return
        busy = true
        scope.launch {
            try {
                val hintedMime = forcedMime.orEmpty()
                val mime = if (hintedMime.startsWith("audio/") || hintedMime.startsWith("video/")) hintedMime
                    else context.contentResolver.getType(uri).orEmpty()
                val track = withContext(Dispatchers.IO) {
                    if (mime.startsWith("video/")) AetherStorage.extractAudioFromVideo(context, uri)
                    else AetherStorage.importAudio(context, uri)
                }
                saveLibrary(listOf(track) + tracks)
                notice = "Saved ‘${track.title}’ to Aether and Music/Aether."
            } catch (error: Exception) {
                notice = error.message ?: "Could not import this media file."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(incoming) {
        val share = incoming ?: return@LaunchedEffect
        try {
            if (share.uri != null) {
                importUri(share.uri, share.mime)
            } else {
                val url = Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(share.text.orEmpty())?.value?.trimEnd('.', ',', ')')
                if (url != null) {
                    val bookmark = AetherTrack(
                        id = "link-${System.currentTimeMillis()}",
                        title = "TikTok link shared",
                        sourceUrl = url
                    )
                    saveLibrary(listOf(bookmark) + tracks)
                    notice = "Saved the TikTok link. TikTok shared a link, not an audio file."
                } else {
                    notice = "TikTok did not share an audio file or a usable link."
                }
            }
        } finally {
            onIncomingConsumed()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            mediaPlayer?.release()
            mediaPlayer = null
        }
    }

    val scheme = if (darkMode) darkColorScheme(
        primary = Color(0xFFB6DFFF),
        secondary = Color(0xFFC3C8FF),
        background = Color(0xFF0D1320),
        surface = Color(0xFF192333),
        onBackground = Color(0xFFF4F7FC),
        onSurface = Color(0xFFF4F7FC)
    ) else lightColorScheme(
        primary = Color(0xFF315F91),
        secondary = Color(0xFF5875A4),
        background = Color(0xFFF0F4FA),
        surface = Color(0xFFF8FAFD),
        onBackground = Color(0xFF182337),
        onSurface = Color(0xFF182337)
    )

    MaterialTheme(colorScheme = scheme) {
        val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                backgroundUri = uri.toString()
                backgroundType = "image"
                AetherStorage.putSetting(context, "background_uri", uri.toString())
                AetherStorage.putSetting(context, "background_type", "image")
                notice = "Photo background applied."
            }
        }
        val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                backgroundUri = uri.toString()
                backgroundType = "video"
                AetherStorage.putSetting(context, "background_uri", uri.toString())
                AetherStorage.putSetting(context, "background_type", "video")
                notice = "Video background applied."
            }
        }
        val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importUri(uri)
        }

        Box(Modifier.fillMaxSize()) {
            AetherBackdrop(uri = backgroundUri, type = backgroundType, darkMode = darkMode)
            RainSnowOverlay(mode = weather, intensity = intensity, speed = speed)
            Box(Modifier.fillMaxSize().background(if (darkMode) Color(0xFF08101C).copy(alpha = if (backgroundUri == null) 0.18f else 0.40f) else Color(0xFFEFF4FA).copy(alpha = if (backgroundUri == null) 0.16f else 0.45f)))

            Column(Modifier.fillMaxSize()) {
                AetherHeader(isPro = isPro, darkMode = darkMode, songCount = tracks.count { it.isAudio })
                AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        (androidx.compose.animation.fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                            androidx.compose.animation.slideInVertically(tween(260)) { it / 18 }) togetherWith
                            (androidx.compose.animation.fadeOut(tween(130)) +
                                androidx.compose.animation.slideOutVertically(tween(180)) { -it / 24 })
                    }, label = "tab-content"
                ) { destination ->
                    when (destination) {
                        MainTab.Library -> LibraryScreen(
                            tracks = tracks,
                            isPro = isPro,
                            busy = busy,
                            onImport = { mediaPicker.launch(arrayOf("audio/*", "video/*")) },
                            onUpgrade = { showUpgrade = true },
                            onPlay = { track ->
                                if (!track.isAudio) {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(track.sourceUrl))) }
                                } else if (playingId == track.id) {
                                    mediaPlayer?.stop(); mediaPlayer?.release(); mediaPlayer = null; playingId = null
                                } else {
                                    mediaPlayer?.release()
                                    mediaPlayer = null
                                    try {
                                        val player = MediaPlayer()
                                        player.setDataSource(track.filePath)
                                        player.setOnPreparedListener { prepared ->
                                            prepared.start()
                                            mediaPlayer = prepared
                                            playingId = track.id
                                        }
                                        player.setOnCompletionListener { completed ->
                                            completed.release()
                                            mediaPlayer = null
                                            playingId = null
                                        }
                                        player.prepareAsync()
                                    } catch (error: Exception) {
                                        notice = error.message ?: "Could not play this audio."
                                    }
                                }
                            },
                            playingId = playingId,
                            onDelete = { track ->
                                if (track.id == playingId) {
                                    mediaPlayer?.release(); mediaPlayer = null; playingId = null
                                }
                                track.filePath.takeIf { it.isNotBlank() }?.let { File(it).delete() }
                                saveLibrary(tracks.filterNot { it.id == track.id })
                            }
                        )
                        MainTab.Effects -> EffectsScreen(
                            weather = weather,
                            intensity = intensity,
                            speed = speed,
                            onWeather = {
                                weather = it
                                AetherStorage.putSetting(context, "weather", it.name)
                            },
                            onIntensity = {
                                intensity = it
                                AetherStorage.putFloat(context, "intensity", it)
                            },
                            onSpeed = {
                                speed = it
                                AetherStorage.putFloat(context, "speed", it)
                            }
                        )
                        MainTab.Settings -> SettingsScreen(
                            darkMode = darkMode,
                            backgroundType = backgroundType,
                            hasBackground = backgroundUri != null,
                            onDarkMode = {
                                darkMode = it
                                AetherStorage.putBoolean(context, "dark", it)
                            },
                            onPickImage = { imagePicker.launch(arrayOf("image/*")) },
                            onPickVideo = { videoPicker.launch(arrayOf("video/*")) },
                            onClearBackground = {
                                backgroundUri = null
                                AetherStorage.putSetting(context, "background_uri", "")
                            }
                        )
                        MainTab.Support -> SupportScreen(isPro = isPro, onOpenTelegram = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TELEGRAM_URL))) }
                        }, onUpgrade = { showUpgrade = true })
                    }
                }
                FrostedNavigationBar(selected = tab, darkMode = darkMode, onSelect = { tab = it })
            }

            if (busy) {
                Surface(
                    color = if (darkMode) Color(0xDD111B2A) else Color(0xDDFBFDFF),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.align(Alignment.Center).padding(28.dp),
                    tonalElevation = 8.dp
                ) {
                    Text("Importing audio…", Modifier.padding(horizontal = 22.dp, vertical = 16.dp), fontWeight = FontWeight.SemiBold)
                }
            }
            notice?.let { message ->
                NoticePill(message = message, darkMode = darkMode, onDismiss = { notice = null }, modifier = Modifier.align(Alignment.TopCenter).padding(top = 94.dp, start = 18.dp, end = 18.dp))
            }
        }

        if (showUpgrade) {
            AlertDialog(
                onDismissRequest = { showUpgrade = false },
                title = { Text(if (isPro) "Aether Pro" else "Unlock Aether Pro") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("$5 one-time • lifetime access")
                        Text("Unlimited saved songs, custom backgrounds, weather effects and Telegram support.")
                        Text("Free edition: up to 50 saved audio files.", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f))
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showUpgrade = false
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TELEGRAM_URL))) }
                    }) { Text("Visit @presssix") }
                },
                dismissButton = { TextButton(onClick = { showUpgrade = false }) { Text("Not now") } }
            )
        }
    }
}

@Composable
private fun AetherHeader(isPro: Boolean, darkMode: Boolean, songCount: Int) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(15.dp))
                .background(Brush.linearGradient(listOf(Color(0xFFB6E5FF), Color(0xFF899BFF), Color(0xFFBAA7FF)))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.WaterDrop, contentDescription = null, tint = Color(0xFF17253B), modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("Aether", fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
            Text(if (isPro) "PRO EDITION" else "YOUR SOUND SPACE", fontSize = 9.sp, letterSpacing = 2.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f), fontWeight = FontWeight.SemiBold)
        }
        Surface(color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f), shape = CircleShape, border = BorderStroke(1.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f))) {
            Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.LibraryMusic, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(if (isPro) "$songCount / ∞" else "$songCount / $FREE_LIMIT", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun LibraryScreen(
    tracks: List<AetherTrack>, isPro: Boolean, busy: Boolean,
    onImport: () -> Unit, onUpgrade: () -> Unit, onPlay: (AetherTrack) -> Unit,
    playingId: String?, onDelete: (AetherTrack) -> Unit
) {
    val songs = tracks.count { it.isAudio }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("Your library", fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp)
                Text("The sounds you keep close.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f))
            }
            Button(
                onClick = onImport,
                enabled = !busy,
                shape = RoundedCornerShape(15.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
            ) {
                Icon(Icons.Outlined.CloudDownload, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import", fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(17.dp))
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(15.dp)).background(Color(0xFF9BCFFF).copy(alpha = 0.17f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.GraphicEq, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(25.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Aether storage", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(if (isPro) "$songs audio files · Unlimited" else "$songs of $FREE_LIMIT audio files saved", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f))
                }
                if (!isPro) TextButton(onClick = onUpgrade) { Text("Go Pro") }
            }
            if (!isPro) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f))) {
                    Box(Modifier.fillMaxWidth((songs.toFloat() / FREE_LIMIT).coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(Brush.horizontalGradient(listOf(Color(0xFF8BCBFF), Color(0xFFB5A6FF)))))
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("RECENTLY SAVED", fontSize = 10.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.58f), modifier = Modifier.weight(1f))
            Text("${tracks.size} items", fontSize = 11.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.52f))
        }
        Spacer(Modifier.height(8.dp))
        if (tracks.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(76.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.LibraryMusic, null, modifier = Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Text("Your library is waiting", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    Text("On TikTok, tap Share → Aether.\nOr import an audio/video file you have permission to use.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f), lineHeight = 18.sp)
                    OutlinedButton(onClick = onImport, shape = RoundedCornerShape(14.dp)) { Text("Import first audio") }
                }
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.weight(1f)) {
                items(tracks, key = { it.id }) { track ->
                    TrackRow(track = track, playing = playingId == track.id, onClick = { onPlay(track) }, onDelete = { onDelete(track) })
                }
            }
        }
    }
}

@Composable
private fun TrackRow(track: AetherTrack, playing: Boolean, onClick: () -> Unit, onDelete: () -> Unit) {
    GlassPanel(Modifier.fillMaxWidth(), padding = 11.dp, corner = 19.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(43.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Color(0xFFB5DFFF).copy(alpha = 0.27f), Color(0xFFAAA2FF).copy(alpha = 0.18f)))), contentAlignment = Alignment.Center) {
                Icon(if (track.isAudio) Icons.Outlined.GraphicEq else Icons.Outlined.Link, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (track.isAudio) "Saved audio · Music/Aether" else "TikTok link · audio not downloaded", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.60f), maxLines = 1)
            }
            IconButton(onClick = onClick, modifier = Modifier.size(38.dp)) {
                Icon(if (playing) Icons.Outlined.Pause else if (track.isAudio) Icons.Outlined.PlayArrow else Icons.Outlined.Link, contentDescription = if (playing) "Pause" else "Open", tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove", tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.48f), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun EffectsScreen(
    weather: WeatherMode, intensity: Float, speed: Float,
    onWeather: (WeatherMode) -> Unit, onIntensity: (Float) -> Unit, onSpeed: (Float) -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        ScreenHeading("Atmosphere", "Set the mood around your sound.")
        GlassPanel(Modifier.fillMaxWidth()) {
            Text("WEATHER OVERLAY", fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WeatherChoice("Off", weather == WeatherMode.Off, Icons.Outlined.WbSunny, { onWeather(WeatherMode.Off) }, Modifier.weight(1f))
                WeatherChoice("Rain", weather == WeatherMode.Rain, Icons.Outlined.WaterDrop, { onWeather(WeatherMode.Rain) }, Modifier.weight(1f))
                WeatherChoice("Snow", weather == WeatherMode.Snow, Icons.Outlined.AcUnit, { onWeather(WeatherMode.Snow) }, Modifier.weight(1f))
            }
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Intensity", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("How much rain or snow appears", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f))
                }
                Text("${intensity.toInt()}%", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            Slider(value = intensity, onValueChange = onIntensity, valueRange = 0f..100f)
            Divider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            Spacer(Modifier.height(11.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Speed", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Control how quickly particles move", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f))
                }
                Text(String.format(Locale.US, "%.1fx", speed), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            Slider(value = speed, onValueChange = onSpeed, valueRange = 0.25f..3f)
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(9.dp))
                Text("Live preview", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(7.dp))
            Text("Your rain and snow settings appear across Aether’s screens. Lower intensity for a subtle atmosphere; raise it for a stronger effect.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f), lineHeight = 18.sp)
        }
    }
}

@Composable
private fun WeatherChoice(label: String, selected: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.20f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.045f), label = "weather-bg")
    Column(
        modifier.clip(RoundedCornerShape(15.dp)).background(bg)
            .border(1.dp, if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.50f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(15.dp))
            .clickable(onClick = onClick).padding(vertical = 13.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f), modifier = Modifier.size(21.dp))
        Spacer(Modifier.height(5.dp))
        Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun SettingsScreen(
    darkMode: Boolean, backgroundType: String, hasBackground: Boolean,
    onDarkMode: (Boolean) -> Unit, onPickImage: () -> Unit, onPickVideo: () -> Unit, onClearBackground: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        ScreenHeading("Personalise", "Make Aether feel like your space.")
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Appearance", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (darkMode) "Dark mode" else "White mode", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("☾", fontSize = 16.sp)
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = darkMode, onCheckedChange = onDarkMode)
                }
            }
            Spacer(Modifier.height(5.dp))
            Text("Switch between a deep night palette and a clean white palette.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f))
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            Text("CUSTOM BACKGROUND", fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f))
            Spacer(Modifier.height(6.dp))
            Text(if (hasBackground) "Your ${if (backgroundType == "video") "video" else "photo"} is applied" else "Choose a photo or video from your device", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(13.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                OutlinedButton(onClick = onPickImage, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("Choose photo") }
                OutlinedButton(onClick = onPickVideo, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("Choose video") }
            }
            if (hasBackground) {
                TextButton(onClick = onClearBackground, modifier = Modifier.align(Alignment.End)) { Text("Reset background") }
            }
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            Text("FROSTED GLASS", fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f))
            Spacer(Modifier.height(8.dp))
            Text("A translucent bottom dock, soft highlights, rounded surfaces and spring-based transitions keep the interface light and fluid.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.64f), lineHeight = 18.sp)
        }
    }
}

@Composable
private fun SupportScreen(isPro: Boolean, onOpenTelegram: () -> Unit, onUpgrade: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        ScreenHeading("Support", "A real person, through Telegram.")
        GlassPanel(Modifier.fillMaxWidth()) {
            Box(Modifier.size(53.dp).clip(RoundedCornerShape(17.dp)).background(Color(0xFF64A8EA).copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.FavoriteBorder, null, tint = Color(0xFF79BFFF), modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.height(13.dp))
            Text("PressSix community", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Questions, help, updates and purchase information.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f), lineHeight = 18.sp)
            Spacer(Modifier.height(15.dp))
            Button(onClick = onOpenTelegram, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(15.dp)) { Text("Join t.me/presssix") }
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (isPro) "Aether Pro" else "Aether Pro · Lifetime", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(if (isPro) "You are using the Pro edition." else "$5 one-time payment · no subscription", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f))
                }
                Text("$5", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(13.dp))
            FeatureLine("Unlimited audio library")
            FeatureLine("Photo and video backgrounds")
            FeatureLine("Rain and snow atmosphere controls")
            FeatureLine("24/7 Telegram support")
            Spacer(Modifier.height(14.dp))
            if (!isPro) OutlinedButton(onClick = onUpgrade, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(15.dp)) { Text("Get lifetime Pro for $5") }
        }
        Text("Support availability and purchases are handled by the PressSix team on Telegram. Aether does not process payments inside the app.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f), lineHeight = 15.sp, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun FeatureLine(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF8EC9FF)))
        Spacer(Modifier.width(9.dp))
        Text(text, fontSize = 12.sp)
    }
}

@Composable
private fun ScreenHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)) {
        Text(title, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp)
        Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f))
    }
}

@Composable
private fun GlassPanel(modifier: Modifier = Modifier, padding: androidx.compose.ui.unit.Dp = 16.dp, corner: androidx.compose.ui.unit.Dp = 22.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(corner)
    Column(
        modifier.shadow(12.dp, shape).clip(shape)
            .background(Brush.verticalGradient(listOf(
                MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
                MaterialTheme.colorScheme.surface.copy(alpha = 0.63f)
            )))
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f), shape)
            .padding(padding),
        content = content
    )
}

@Composable
private fun FrostedNavigationBar(selected: MainTab, darkMode: Boolean, onSelect: (MainTab) -> Unit) {
    val items = listOf(
        MainTab.Library to Icons.Outlined.LibraryMusic,
        MainTab.Effects to Icons.Outlined.AutoAwesome,
        MainTab.Settings to Icons.Outlined.Settings,
        MainTab.Support to Icons.Outlined.FavoriteBorder
    )
    val shape = RoundedCornerShape(28.dp)
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 17.dp, end = 17.dp, top = 7.dp, bottom = 10.dp)
            .shadow(22.dp, shape).clip(shape)
            .background(Brush.verticalGradient(if (darkMode) listOf(Color(0xD92A3547), Color(0xD91B2637)) else listOf(Color(0xE8FFFFFF), Color(0xDDE7EEF8))))
            .border(1.dp, if (darkMode) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.85f), shape)
            .padding(horizontal = 7.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (item, icon) ->
            val active = selected == item
            val scale by animateFloatAsState(if (active) 1f else 0.92f, spring(dampingRatio = 0.64f, stiffness = 430f), label = "nav-scale")
            val tint by animateColorAsState(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f), tween(180), label = "nav-tint")
            val pill by animateDpAsState(if (active) 0.dp else 5.dp, spring(dampingRatio = 0.72f), label = "nav-pill")
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                    .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
                    .clickable { onSelect(item) }.padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(icon, contentDescription = item.label, tint = tint, modifier = Modifier.size((19f * scale).dp))
                Spacer(Modifier.height(3.dp))
                Text(item.label, color = tint, fontSize = 9.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                Box(Modifier.width(13.dp).height(2.dp).clip(CircleShape).background(if (active) tint else Color.Transparent))
            }
        }
    }
}

@Composable
private fun AetherBackdrop(uri: String?, type: String, darkMode: Boolean) {
    val context = LocalContext.current
    if (uri == null) {
        Box(Modifier.fillMaxSize().background(
            if (darkMode) Brush.linearGradient(listOf(Color(0xFF101C2D), Color(0xFF111827), Color(0xFF202238)))
            else Brush.linearGradient(listOf(Color(0xFFE7F1FC), Color(0xFFF6F8FC), Color(0xFFE9EAF8)))
        ))
    } else if (type == "video") {
        val videoView = remember(uri) {
            VideoView(context).apply {
                setVideoURI(Uri.parse(uri))
                setOnPreparedListener { player ->
                    player.isLooping = true
                    player.setVolume(0f, 0f)
                    start()
                }
            }
        }
        AndroidView(factory = { videoView }, modifier = Modifier.fillMaxSize())
        DisposableEffect(videoView) { onDispose { videoView.stopPlayback() } }
    } else {
        val bitmap by produceState<Bitmap?>(null, uri) {
            value = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
                        val options = BitmapFactory.Options().apply { inSampleSize = 2 }
                        BitmapFactory.decodeStream(input, null, options)
                    }
                } catch (_: Exception) { null }
            }
        }
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else Box(Modifier.fillMaxSize().background(if (darkMode) Color(0xFF101C2D) else Color(0xFFE7F1FC)))
    }
}

@Composable
private fun RainSnowOverlay(mode: WeatherMode, intensity: Float, speed: Float) {
    if (mode == WeatherMode.Off || intensity <= 0f) return
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(mode, speed) {
        var previous = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                val delta = if (previous == 0L) 0f else (now - previous) / 1_000_000_000f
                phase = (phase + delta * speed * 0.18f) % 1f
                previous = now
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val count = (intensity * 1.28f).toInt().coerceIn(0, 128)
        for (i in 0 until count) {
            val seed = ((i * 73) % 127) / 127f
            val progress = (phase + i * 0.019f) % 1f
            val xBase = seed * size.width
            val y = progress * size.height
            if (mode == WeatherMode.Rain) {
                drawLine(
                    color = Color(0xFFC8E7FF).copy(alpha = 0.18f + intensity / 650f),
                    start = Offset(xBase, y),
                    end = Offset(xBase - 3.5f, y + 15f + speed * 5f),
                    strokeWidth = 1.2f
                )
            } else {
                val drift = sin(progress * (PI.toFloat() * 2f) + i) * 17f
                drawCircle(
                    color = Color.White.copy(alpha = 0.42f + intensity / 260f),
                    radius = 1.1f + seed * 1.8f,
                    center = Offset(xBase + drift, y)
                )
            }
        }
    }
}

@Composable
private fun NoticePill(message: String, darkMode: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val bg = if (darkMode) Color(0xEE26364A) else Color(0xEEF9FCFF)
    Surface(modifier = modifier.clickable(onClick = onDismiss), color = bg, contentColor = if (darkMode) Color.White else Color(0xFF1D2C40), shape = RoundedCornerShape(16.dp), shadowElevation = 10.dp, border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))) {
        Text(message, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 17.sp)
    }
}
