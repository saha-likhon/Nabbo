package com.sahalikhon.yoink.feature

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.VideoView
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.sahalikhon.yoink.R
import com.sahalikhon.yoink.ui.theme.YoinkTheme
import kotlinx.coroutines.delay
import java.io.File

/**
 * In-app player for downloaded files (beta.11). Media3/ExoPlayer is not in
 * the offline dependency cache, so this uses the platform VideoView
 * (MediaPlayer) — it plays exactly the MP4/M4A/MP3 files Yoink downloads,
 * with no "Open with" hop to another player that may reject the codec.
 */
class PlayerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra(EXTRA_PATH)
        val uriString = intent.getStringExtra(EXTRA_URI)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val mime = intent.getStringExtra(EXTRA_MIME).orEmpty()
        val uri: Uri? = when {
            !path.isNullOrBlank() -> Uri.fromFile(File(path))
            !uriString.isNullOrBlank() -> Uri.parse(uriString)
            else -> null
        }
        if (uri == null) {
            finish()
            return
        }
        setContent {
            YoinkTheme(look = com.sahalikhon.yoink.data.model.LookAndFeelSettings()) {
                PlayerScreen(
                    uri = uri,
                    title = title,
                    isAudio = mime.startsWith("audio"),
                    onBack = { finish() },
                    onFullscreen = { fullscreen ->
                        requestedOrientation = if (fullscreen) {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }
                        val controller = WindowInsetsControllerCompat(window, window.decorView)
                        if (fullscreen) {
                            WindowCompat.setDecorFitsSystemWindows(window, false)
                            controller.hide(WindowInsetsCompat.Type.systemBars())
                            controller.systemBarsBehavior =
                                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        } else {
                            WindowCompat.setDecorFitsSystemWindows(window, true)
                            controller.show(WindowInsetsCompat.Type.systemBars())
                        }
                    }
                )
            }
        }
    }

    companion object {
        const val EXTRA_PATH = "extra_path"
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_MIME = "extra_mime"
    }
}

@Composable
private fun PlayerScreen(
    uri: Uri,
    title: String,
    isAudio: Boolean,
    onBack: () -> Unit,
    onFullscreen: (Boolean) -> Unit
) {
    var videoView by remember { mutableStateOf<VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    var positionMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableStateOf(0f) }
    var fullscreen by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    // True when the file's video codec has no decoder on this phone
    // (VP9/AV1 inside MP4 is the usual case): MediaPlayer then plays the
    // sound over a black screen instead of reporting an error.
    var unsupportedCodec by remember { mutableStateOf(false) }
    var renderingStarted by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(uri, isAudio) {
        if (!isAudio) {
            unsupportedCodec = !kotlinx.coroutines.withContext(
                kotlinx.coroutines.Dispatchers.IO
            ) { hasSupportedVideoDecoder(context, uri) }
        }
    }
    // Safety net: playing but no first frame rendered within 4 s means a
    // black screen — say so instead of leaving the user staring at it.
    LaunchedEffect(playing, renderingStarted) {
        if (playing && !renderingStarted && !isAudio) {
            delay(4000)
            if (playing && !renderingStarted) unsupportedCodec = true
        }
    }

    DisposableEffect(Unit) {
        onDispose { videoView?.stopPlayback() }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                videoView?.let { if (it.isPlaying) { it.pause(); playing = false } }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(videoView, playing) {
        while (true) {
            val view = videoView
            if (view != null && !scrubbing) {
                runCatching {
                    positionMs = view.currentPosition
                    if (durationMs <= 0 && view.duration > 0) durationMs = view.duration
                    playing = view.isPlaying
                }
            }
            delay(400)
        }
    }

    Surface(Modifier.fillMaxSize(), color = Color.Black) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                        tint = Color.White
                    )
                }
                Text(
                    title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        fullscreen = !fullscreen
                        onFullscreen(fullscreen)
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        if (fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                        contentDescription = stringResource(R.string.b11_fullscreen),
                        tint = Color.White
                    )
                }
            }

            Box(
                Modifier.weight(1f).fillMaxWidth().background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setVideoURI(uri)
                            setOnPreparedListener { player ->
                                durationMs = player.duration
                                start()
                                playing = true
                            }
                            setOnCompletionListener {
                                playing = false
                                positionMs = durationMs
                            }
                            setOnErrorListener { _, _, _ ->
                                error = true
                                playing = false
                                true
                            }
                            setOnInfoListener { _, what, _ ->
                                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                                    renderingStarted = true
                                }
                                false
                            }
                            videoView = this
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                if (isAudio) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Outlined.MusicNote,
                            contentDescription = null,
                            tint = Color(0xFFF2B134),
                            modifier = Modifier.size(72.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    }
                }
                if (error || unsupportedCodec) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            stringResource(
                                if (unsupportedCodec) R.string.b11_player_unsupported_codec
                                else R.string.b11_player_error
                            ),
                            color = Color.White
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = {
                            runCatching {
                                val view = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, if (isAudio) "audio/*" else "video/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(
                                    Intent.createChooser(
                                        view,
                                        context.getString(R.string.b11_open_with)
                                    )
                                )
                            }
                        }) {
                            Text(stringResource(R.string.b11_open_with))
                        }
                    }
                }
            }

            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                val fraction = when {
                    scrubbing -> scrubValue
                    durationMs > 0 -> (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                    else -> 0f
                }
                Slider(
                    value = fraction,
                    onValueChange = {
                        scrubbing = true
                        scrubValue = it
                    },
                    onValueChangeFinished = {
                        if (durationMs > 0) {
                            videoView?.seekTo((scrubValue * durationMs).toInt())
                            positionMs = (scrubValue * durationMs).toInt()
                        }
                        scrubbing = false
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        formatTime(if (scrubbing) (scrubValue * durationMs).toInt() else positionMs),
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall
                    )
                    IconButton(
                        onClick = {
                            val view = videoView ?: return@IconButton
                            if (view.isPlaying) {
                                view.pause()
                                playing = false
                            } else {
                                if (durationMs > 0 && positionMs >= durationMs - 300) {
                                    view.seekTo(0)
                                }
                                view.start()
                                playing = true
                            }
                        },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(
                            if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = stringResource(
                                if (playing) R.string.b11_pause else R.string.b11_play
                            ),
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    Text(
                        formatTime(durationMs),
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
        }
    }
}

/**
 * True if this phone has a decoder for the file's video track. Files with
 * no video track, or that cannot be inspected, return true so playback is
 * attempted as before; only a positively unsupported codec returns false.
 */
private fun hasSupportedVideoDecoder(context: Context, uri: Uri): Boolean {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(context, uri, null)
        var supported = true
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/")) {
                supported = runCatching {
                    MediaCodecList(MediaCodecList.REGULAR_CODECS)
                        .findDecoderForFormat(format) != null
                }.getOrDefault(true)
                break
            }
        }
        supported
    } catch (e: Exception) {
        true
    } finally {
        runCatching { extractor.release() }
    }
}

private fun formatTime(ms: Int): String {
    if (ms <= 0) return "0:00"
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
