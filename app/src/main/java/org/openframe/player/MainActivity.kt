package org.openframe.player

import android.net.Uri
import androidx.core.net.toUri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Format
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder

@UnstableApi
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val darkTheme = isSystemInDarkTheme()
            val colors = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme -> dynamicDarkColorScheme(this)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(this)
                darkTheme -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) { OpenFramePlayer() }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
private fun OpenFramePlayer() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var selectedVideoUri by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedVideo = selectedVideoUri?.let(Uri::parse)
    var mediaLoadRequestId by rememberSaveable { mutableIntStateOf(0) }
    var restorePositionMs by rememberSaveable { mutableLongStateOf(0L) }
    var restorePlayWhenReady by rememberSaveable { mutableStateOf(true) }
    var playbackState by remember { mutableStateOf("Idle") }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var videoInfo by remember { mutableStateOf("Video: not loaded") }
    var audioTrackCount by remember { mutableIntStateOf(0) }
    var subtitleTrackCount by remember { mutableIntStateOf(0) }
    var resumeAfterForeground by remember { mutableStateOf(false) }

    val player = remember(context) {
        ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .build()
    }

    fun updateVideoInfo(format: Format?, size: VideoSize) {
        val width = if (size.width > 0) size.width else format?.width ?: 0
        val height = if (size.height > 0) size.height else format?.height ?: 0
        val dimensions = if (width > 0 && height > 0) "$width×$height" else "size unavailable"
        val frameRate = format?.frameRate ?: -1f
        val fps = if (frameRate > 0f && frameRate.isFinite()) {
            " · ${"%.2f".format(frameRate)} fps"
        } else {
            ""
        }
        videoInfo = "Video: $dimensions$fps"
    }
    val openVideo = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            playbackError = null
            playbackState = "Preparing"
            videoInfo = "Video: not loaded"
            audioTrackCount = 0
            subtitleTrackCount = 0
            restorePositionMs = 0L
            restorePlayWhenReady = true
            selectedVideoUri = uri.toString()
            mediaLoadRequestId += 1
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                playbackState = when (state) {
                    Player.STATE_IDLE -> "Idle"
                    Player.STATE_BUFFERING -> "Buffering"
                    Player.STATE_READY -> if (player.isPlaying) "Playing" else "Ready / paused"
                    Player.STATE_ENDED -> "Ended"
                    else -> "Unknown"
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playbackState = if (isPlaying) "Playing" else when (player.playbackState) {
                    Player.STATE_BUFFERING -> "Buffering"
                    Player.STATE_ENDED -> "Ended"
                    Player.STATE_IDLE -> "Idle"
                    else -> "Ready / paused"
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = error.localizedMessage ?: "Unknown playback error"
                playbackState = "Playback error"
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                audioTrackCount = audio.sumOf { it.length }
                subtitleTrackCount = text.sumOf { it.length }
                updateVideoInfo(player.videoFormat, player.videoSize)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                updateVideoInfo(player.videoFormat, videoSize)
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    // Capture state before Activity state saving so it survives recreation.
                    restorePositionMs = player.currentPosition.coerceAtLeast(0L)
                    restorePlayWhenReady = player.playWhenReady
                    resumeAfterForeground = restorePlayWhenReady
                    if (player.playWhenReady) player.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    // The same Player retains its position; a recreated Player restores it below.
                    if (resumeAfterForeground) {
                        player.play()
                        resumeAfterForeground = false
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(selectedVideoUri, mediaLoadRequestId, player) {
        val uriString = selectedVideoUri
        if (uriString == null) {
            player.clearMediaItems()
        } else {
            player.setMediaItem(
                MediaItem.fromUri(uriString.toUri()),
                restorePositionMs
            )
            player.prepare()
            player.playWhenReady = restorePlayWhenReady
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("OpenFrame") }) }) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                if (selectedVideo == null) {
                    Text("Choose a video to begin playback.", style = MaterialTheme.typography.bodyLarge)
                } else {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                this.player = player
                                useController = true
                                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                            }
                        },
                        update = { it.player = player }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { openVideo.launch(arrayOf("video/*")) }, modifier = Modifier.weight(1f)) {
                    Text(if (selectedVideo == null) "Open video" else "Choose video")
                }
                OutlinedButton(
                    onClick = {
                        val shouldResume = player.playWhenReady
                        restorePositionMs = 0L
                        player.seekTo(0L)
                        if (shouldResume) player.play() else player.pause()
                    },
                    enabled = selectedVideo != null
                ) { Text("Restart") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { showTrackDialog(context, player, C.TRACK_TYPE_AUDIO, "Audio") },
                    enabled = selectedVideo != null && audioTrackCount > 0,
                    modifier = Modifier.weight(1f)
                ) { Text("Audio ($audioTrackCount)") }
                OutlinedButton(
                    onClick = { showTrackDialog(context, player, C.TRACK_TYPE_TEXT, "Subtitles") },
                    enabled = selectedVideo != null && subtitleTrackCount > 0,
                    modifier = Modifier.weight(1f)
                ) { Text("Subtitles ($subtitleTrackCount)") }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Playback: $playbackState", style = MaterialTheme.typography.labelLarge)
                Text(videoInfo, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "Audio tracks: $audioTrackCount · Subtitle tracks: $subtitleTrackCount",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                playbackError?.let {
                    Text("Unable to play this file: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text("Phase 1 · Playback foundation", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@UnstableApi
private fun showTrackDialog(
    context: android.content.Context,
    player: ExoPlayer,
    trackType: Int,
    title: String
) {
    TrackSelectionDialogBuilder(context, title, player, trackType).build().show()
}
