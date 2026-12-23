package app.dualdeck.hanjm

import android.os.Bundle
import android.app.PictureInPictureParams
import android.app.PendingIntent
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.util.Rational
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import app.dualdeck.hanjm.ui.DualDeckApp
import app.dualdeck.hanjm.ui.ACTION_PIP_TOGGLE_PLAY
import app.dualdeck.hanjm.ui.KEY_ALLOW_PIP_MODE
import app.dualdeck.hanjm.ui.VideoPictureInPictureHost
import app.dualdeck.hanjm.ui.pictureInPictureRational
import app.dualdeck.hanjm.ui.shouldAutoEnterPictureInPicture
import android.os.Build

class MainActivity : ComponentActivity() {
    companion object { const val DOWNLOADS = "app.dualdeck.hanjm.DOWNLOADS" }
    internal var openDownloads by mutableStateOf(false)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    internal fun handleIncomingIntent(intent: Intent) {
        if (intent.action == DOWNLOADS) openDownloads = true
    }

    internal var turnPage: ((Int) -> Unit)? = null
    internal var readerAutoKeyEvent: ((KeyEvent) -> Boolean)? = null
    internal var floatingPlayer by mutableStateOf<ExoPlayer?>(null)
        private set
    private var pipHost: VideoPictureInPictureHost? = null
    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_PIP_TOGGLE_PLAY) return
            pipHost?.onTogglePlayPause?.invoke()
            updatePipParams()
        }
    }

    internal fun startFloating(player: ExoPlayer, aspectRatio: Float? = null) {
        floatingPlayer = player
        val params = buildPipParams(
            pipHost?.takeIf { it.player === player },
            aspectRatio = aspectRatio,
            autoEnter = false
        )
        if (!runCatching { enterPictureInPictureMode(params) }.getOrDefault(false)) {
            floatingPlayer = null
            android.widget.Toast.makeText(this, "无法进入画中画，请检查系统权限", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    internal fun registerPipHost(host: VideoPictureInPictureHost) {
        pipHost = host
        updatePipParams()
    }

    internal fun unregisterPipHost(host: VideoPictureInPictureHost) {
        if (pipHost !== host) return
        pipHost = null
        if (floatingPlayer === host.player) floatingPlayer = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                setPictureInPictureParams(
                    PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()
                )
            }
        }
    }

    internal fun clearFloatingPlayer(player: ExoPlayer) {
        val host = pipHost?.takeIf { it.player === player }
        if (host != null) {
            unregisterPipHost(host)
        } else if (floatingPlayer === player) {
            floatingPlayer = null
        }
    }

    private fun pipEnabled(): Boolean =
        getSharedPreferences("playback", MODE_PRIVATE).getBoolean(KEY_ALLOW_PIP_MODE, true)

    private fun buildPipParams(
        host: VideoPictureInPictureHost?,
        aspectRatio: Float? = host?.aspectRatio,
        autoEnter: Boolean
    ): PictureInPictureParams {
        val (numerator, denominator) = pictureInPictureRational(aspectRatio ?: (16f / 9f))
        val toggleIntent = PendingIntent.getBroadcast(
            this,
            0,
            Intent(ACTION_PIP_TOGGLE_PLAY).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val icon = if (host?.playing == true) {
            Icon.createWithResource(this, android.R.drawable.ic_media_pause)
        } else {
            Icon.createWithResource(this, android.R.drawable.ic_media_play)
        }
        val action = RemoteAction(
            icon,
            "播放/暂停",
            "播放/暂停",
            toggleIntent
        )
        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational(numerator, denominator))
            .setActions(listOf(action))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(
                        autoEnter && shouldAutoEnterPictureInPicture(
                            enabled = pipEnabled(),
                            isPlaying = host?.eligible == true
                        )
                    )
                }
            }
            .build()
    }

    internal fun updatePipParams() {
        val host = pipHost ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            setPictureInPictureParams(
                buildPipParams(host, autoEnter = true)
            )
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val host = pipHost ?: return
        if (!host.eligible || !pipEnabled()) return
        floatingPlayer = host.player
        runCatching {
            enterPictureInPictureMode(buildPipParams(host, autoEnter = true))
        }.onFailure { floatingPlayer = null }
    }

    override fun onPictureInPictureModeChanged(inPip: Boolean, config: Configuration) {
        super.onPictureInPictureModeChanged(inPip, config)
        if (!inPip) {
            floatingPlayer = null
            updatePipParams()
        } else {
            updatePipParams()
        }
    }

    override fun onStop() {
        if (!isInPictureInPictureMode) floatingPlayer?.pause()
        super.onStop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (readerAutoKeyEvent?.invoke(event) == true) return true
        val reader = turnPage ?: return super.dispatchKeyEvent(event)
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) reader(direction)
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(pipActionReceiver, IntentFilter(ACTION_PIP_TOGGLE_PLAY), RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(pipActionReceiver, IntentFilter(ACTION_PIP_TOGGLE_PLAY))
        }
        openDownloads = savedInstanceState == null && intent.action == DOWNLOADS
        setContent { VideoHost { DualDeckApp() } }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipActionReceiver) }
        pipHost = null
        floatingPlayer = null
        super.onDestroy()
    }

    @Composable
    internal fun VideoHost(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize()) {
            content()
            floatingPlayer?.let { video ->
                AndroidView(
                    factory = { PlayerView(it).apply { useController = false } },
                    update = { it.player = video },
                    onRelease = { it.player = null },
                    modifier = Modifier.fillMaxSize().background(Color.Black)
                )
            }
        }
    }
}
