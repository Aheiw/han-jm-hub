/*
 * Adapted from Han1meViewer MpvKernel.kt, Apache-2.0.
 * The kernel is shared across surfaces and initialized only when selected.
 */
package app.dualdeck.hanjm.ui

import android.content.Context
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.dualdeck.hanjm.data.HANIME_HOME_URL
import app.dualdeck.hanjm.data.HanimeKeyframe
import `is`.xyz.mpv.MPVLib
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

internal object MpvEngine {
    @Volatile var owner: Any? = null
    @Volatile var surface: Surface? = null
    @Volatile var generation = 0
        private set
    private var initialized = false
    private var configuredOptions = emptyMap<String, String>()
    private var nativeOwner: Any? = null
    private var nativeSurface: Surface? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var surfaceGeneration = 0L
    @Volatile private var requestedSurfaceSize: String? = null
    private val controlThread = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "mpv-control").apply { priority = Thread.NORM_PRIORITY + 1 }
    }
    private val controlDispatcher = controlThread.asCoroutineDispatcher()
    @Volatile var playback = MpvPlaybackState()
        private set

    private fun invalidateSurfaceSize() {
        surfaceGeneration++
        requestedSurfaceSize = null
    }

    fun attach(
        context: Context,
        token: Any,
        target: Surface,
        onReady: (Int) -> Unit,
        onFailure: () -> Unit
    ) {
        invalidateSurfaceSize()
        val requestGeneration = surfaceGeneration
        owner = token
        surface = target
        val appContext = context.applicationContext
        controlThread.execute {
            if (owner !== token || surface !== target ||
                surfaceGeneration != requestGeneration || !target.isValid
            ) return@execute
            val attached = try {
                val options = hanimeMpvOptionValues(readHanimeMpvSettings(appContext))
                if (initialized && options != configuredOptions && nativeOwner == null) {
                    MPVLib.removeObserver(playback)
                    MPVLib.destroy()
                    initialized = false
                }
                if (!initialized) {
                    val cert = File(appContext.filesDir, "mpv-cacert.pem")
                    appContext.assets.open("cacert.pem").use { input ->
                        cert.outputStream().use { input.copyTo(it) }
                    }
                    MPVLib.create(appContext)
                    MPVLib.setOptionString("config", "no")
                    MPVLib.setOptionString("idle", "yes")
                    MPVLib.setOptionString("gpu-context", "android")
                    MPVLib.setOptionString("keep-open", "yes")
                    MPVLib.setOptionString("tls-ca-file", cert.absolutePath)
                    MPVLib.setOptionString("http-header-fields", "Referer: $HANIME_HOME_URL")
                    MPVLib.setOptionString("user-agent", app.dualdeck.hanjm.data.HanimeRepository.USER_AGENT)
                    options.forEach { (option, value) -> MPVLib.setOptionString(option, value) }
                    MPVLib.init()
                    configuredOptions = options
                    initialized = true
                    generation++
                }
                if (owner !== token || surface !== target ||
                    surfaceGeneration != requestGeneration || !target.isValid
                ) return@execute
                if (nativeOwner !== token) {
                    // A new player must not consume the previous video's cached events.
                    MPVLib.removeObserver(playback)
                    playback = MpvPlaybackState()
                    MPVLib.addObserver(playback)
                    playback.observe()
                }
                nativeOwner = token
                nativeSurface = target
                MPVLib.attachSurface(target)
                MPVLib.setPropertyString("vo", configuredOptions["vo"] ?: "gpu")
                MPVLib.setOptionString("force-window", "yes")
                true
            } catch (_: LinkageError) {
                false
            } catch (_: Exception) {
                false
            }
            mainHandler.post {
                if (owner === token && surface === target &&
                    surfaceGeneration == requestGeneration
                ) {
                    if (attached) onReady(generation) else onFailure()
                }
            }
        }
    }

    fun detach(token: Any, target: Surface?) {
        if (owner !== token || surface !== target || target == null) return
        invalidateSurfaceSize()
        surface = null
        controlThread.execute {
            if (nativeOwner === token && nativeSurface === target) detachNativeSurface()
        }
    }

    private fun detachNativeSurface() {
        if (nativeSurface == null) return
        // Clearing vo/force-window here can stall MPV while SurfaceView is
        // already being destroyed. Detach the window without reconfiguring it.
        MPVLib.detachSurface()
        nativeSurface = null
    }

    fun submit(token: Any, action: () -> Unit) {
        controlThread.execute {
            if (owner === token && nativeOwner === token) action()
        }
    }

    fun command(token: Any, vararg arguments: String) {
        submit(token) { MPVLib.command(arrayOf(*arguments)) }
    }

    fun setPaused(token: Any, value: Boolean) {
        submit(token) { MPVLib.setPropertyBoolean("pause", value) }
    }

    fun setSpeed(token: Any, value: Double) {
        submit(token) { MPVLib.setPropertyDouble("speed", value) }
    }

    fun setLooping(token: Any, value: Boolean) {
        submit(token) { MPVLib.setPropertyString("loop-file", if (value) "inf" else "no") }
    }

    suspend fun load(
        token: Any,
        url: String,
        startSeconds: Double,
        paused: Boolean,
        speed: Double
    ): Boolean =
        withContext(controlDispatcher) {
            if (owner !== token || nativeOwner !== token) return@withContext false
            playback.prepareForLoad(startSeconds)
            MPVLib.setOptionString("start", if (startSeconds > 0.0) startSeconds.toString() else "none")
            MPVLib.setPropertyDouble("speed", speed)
            MPVLib.setPropertyBoolean("pause", paused)
            MPVLib.command(arrayOf("loadfile", url, "replace"))
            true
        }

    fun resizeSurface(token: Any, target: Surface, width: Int, height: Int) {
        if (owner !== token || surface !== target || width <= 0 || height <= 0) return
        val size = "${width}x$height"
        if (requestedSurfaceSize == size) return
        requestedSurfaceSize = size
        val requestGeneration = surfaceGeneration
        // Renderer reconfiguration can block synchronous property writes.
        controlThread.execute {
            if (surfaceGeneration == requestGeneration && owner === token &&
                surface === target && requestedSurfaceSize == size
            ) {
                MPVLib.setPropertyString("android-surface-size", size)
            }
        }
    }

    suspend fun applyAnime4k(
        token: Any,
        mode: HanimeAnime4kMode,
        command: Array<String>
    ): Boolean = withContext(controlDispatcher) {
        if (owner !== token || nativeOwner !== token) return@withContext false
        runCatching {
            if (mode == HanimeAnime4kMode.OFF) {
                MPVLib.command(HanimeAnimeShaders.clearCommand())
                MPVLib.setPropertyString("glsl-shaders", "")
                playback.clearShaderState()
            } else {
                playback.acceptShaderUpdates()
                MPVLib.command(command)
            }
        }.isSuccess
    }

    fun release(token: Any) {
        if (owner !== token) return
        invalidateSurfaceSize()
        owner = null
        surface = null
        // Invalidate queued commands now; native cleanup stays ahead of the next attach.
        controlThread.execute {
            if (nativeOwner === token) {
                runCatching { MPVLib.command(arrayOf("stop")) }
                runCatching { detachNativeSurface() }
                nativeOwner = null
                playback.prepareForLoad(0.0)
            }
        }
    }
}

@Composable
internal fun MpvPlayer(
    url: String,
    code: String,
    speed: Float,
    reloadGeneration: Long = 0L,
    onFailure: () -> Unit = {},
    onNextEpisode: () -> Unit = {},
    keyframes: List<HanimeKeyframe> = emptyList(),
    playerOptions: HanimeMpvSettings? = null,
    keyframeSeekRequest: VideoSeekRequest? = null,
    onKeyframeSeekHandled: (Long) -> Unit = {},
    onPositionChanged: (Long) -> Unit = {},
    onPlayingChanged: (Boolean) -> Unit = {},
    fallback: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? android.app.Activity
    val options = playerOptions ?: remember(context) { readHanimeMpvSettings(context) }
    val prefs = remember { context.getSharedPreferences("hanime_positions", 0) }
    val playbackSettings = remember { context.getSharedPreferences("playback", 0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val token = remember { Any() }
    val currentOnFailure by rememberUpdatedState(onFailure)
    val currentOnNextEpisode by rememberUpdatedState(onNextEpisode)
    val currentOnKeyframeSeekHandled by rememberUpdatedState(onKeyframeSeekHandled)
    val currentOnPositionChanged by rememberUpdatedState(onPositionChanged)
    val currentOnPlayingChanged by rememberUpdatedState(onPlayingChanged)
    var fullscreen by rememberSaveable(code) { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var engineGeneration by remember { mutableIntStateOf(0) }
    var error by remember(url) { mutableStateOf(false) }
    LaunchedEffect(error) { if (error) currentOnFailure() }
    var controls by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(false) }
    var looping by remember { mutableStateOf(playbackSettings.getBoolean("repeat_one", false)) }
    var position by remember(code) { mutableDoubleStateOf(prefs.getLong(code, 0) / 1000.0) }
    var duration by remember(url) { mutableDoubleStateOf(0.0) }
    var videoAspectRatio by remember(url) { mutableStateOf<Float?>(null) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    var loaded by remember { mutableStateOf<String?>(null) }
    var loadedGeneration by remember { mutableIntStateOf(-1) }
    var loadedReloadGeneration by remember { mutableLongStateOf(-1L) }
    var resumeValidated by remember(url) { mutableStateOf(false) }
    var advancedFromEnded by remember(url) { mutableStateOf(false) }
    var indicator by remember { mutableStateOf<VideoGestureIndicator?>(null) }
    var speedBeforeBoost by remember { mutableDoubleStateOf(speed.toDouble()) }
    var speedBoosted by remember { mutableStateOf(false) }
    var gestureLocked by rememberSaveable(code) { mutableStateOf(false) }
    var lockControlVisible by rememberSaveable(code) { mutableStateOf(false) }
    var anime4kMode by remember(options.anime4kMode) { mutableStateOf(options.anime4kMode) }
    var shaderUnavailable by remember { mutableStateOf(false) }
    LaunchedEffect(fullscreen) {
        if (!fullscreen) {
            gestureLocked = false
            lockControlVisible = false
        }
    }
    LaunchedEffect(gestureLocked, lockControlVisible) {
        if (gestureLocked && lockControlVisible) {
            delay(3_000)
            lockControlVisible = false
        }
    }
    val useLargeVideoLayout = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val orientationManager = remember(activity) { activity?.let(::HanimeOrientationManager) }
    val latestFullscreen by rememberUpdatedState(fullscreen)
    val latestVideoAspectRatio by rememberUpdatedState(videoAspectRatio)
    val lastAutoFullscreenTime = remember { mutableLongStateOf(0L) }
    SideEffect {
        orientationManager?.onOrientationChanged = { orientation ->
            val now = System.currentTimeMillis()
            val portraitVideo = latestVideoAspectRatio?.let { it < 1.2f } ?: false
            val playerReady = ready && !MpvEngine.playback.ended &&
                !MpvEngine.playback.idle
            if (!useLargeVideoLayout && playerReady && !portraitVideo) {
                if (orientation.isLandscape && !latestFullscreen &&
                    now - lastAutoFullscreenTime.longValue > 2_000L
                ) {
                    lastAutoFullscreenTime.longValue = now
                    fullscreen = true
                } else if (orientation == HanimeDeviceOrientation.PORTRAIT && latestFullscreen) {
                    fullscreen = false
                }
            }
        }
    }
    DisposableEffect(lifecycle, orientationManager) {
        val manager = orientationManager
        if (manager == null) {
            onDispose {}
        } else {
            lifecycle.addObserver(manager)
            onDispose {
                lifecycle.removeObserver(manager)
                manager.disable()
            }
        }
    }
    var capturedOrientation by remember { mutableStateOf(false) }
    var orientationBeforeFullscreen by remember {
        mutableIntStateOf(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
    }
    fun restoreOrientation() {
        val target = activity ?: return
        if (capturedOrientation) {
            target.requestedOrientation = orientationBeforeFullscreen
            capturedOrientation = false
        }
    }
    DisposableEffect(Unit) {
        onDispose { restoreOrientation() }
    }
    LaunchedEffect(fullscreen, videoAspectRatio) {
        val target = activity ?: return@LaunchedEffect
        if (!fullscreen) {
            restoreOrientation()
            return@LaunchedEffect
        }
        if (!capturedOrientation) {
            orientationBeforeFullscreen = target.requestedOrientation
            capturedOrientation = true
        }
        videoAspectRatio?.let { ratio ->
            target.requestedOrientation = if (ratio >= 1.2f) {
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
    }

    fun save() {
        if (duration <= 0) return
        val saved = videoResumePosition((position * 1000).toLong(), (duration * 1000).toLong())
        if (saved == 0L) prefs.edit().remove(code).apply()
        else prefs.edit().putLong(code, saved).apply()
    }
    fun restoreSpeed() {
        if (speedBoosted && MpvEngine.owner === token) {
            MpvEngine.setSpeed(token, speedBeforeBoost)
        }
        speedBoosted = false
    }
    fun togglePlaying() {
        if (!ready || MpvEngine.owner !== token) return
        if (MpvEngine.playback.ended) {
            MpvEngine.command(token, "seek", "0", "absolute", "exact")
            advancedFromEnded = false
            paused = false
        } else paused = !paused
        MpvEngine.setPaused(token, paused)
    }
    val callback = remember(token) {
        object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                ready = false
                MpvEngine.attach(context, token, holder.surface, onReady = {
                    engineGeneration = it
                    ready = true
                }, onFailure = { error = true })
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                MpvEngine.resizeSurface(token, holder.surface, width, height)
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                if (MpvEngine.surface === holder.surface) {
                    ready = false
                    MpvEngine.detach(token, holder.surface)
                }
            }
        }
    }
    DisposableEffect(token, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && MpvEngine.owner === token) {
                restoreSpeed()
                MpvEngine.setPaused(token, true)
                paused = true
                save()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (MpvEngine.owner === token) {
                restoreSpeed()
                save()
                MpvEngine.release(token)
            }
        }
    }
    LaunchedEffect(ready, speed, speedBoosted) {
        if (ready && !speedBoosted && MpvEngine.owner === token) {
            MpvEngine.setSpeed(token, speed.toDouble())
        }
    }
    LaunchedEffect(ready, looping) {
        if (ready && MpvEngine.owner === token) {
            MpvEngine.setLooping(token, looping)
        }
    }
    LaunchedEffect(ready, engineGeneration, anime4kMode) {
        if (!ready || MpvEngine.owner !== token) return@LaunchedEffect
        shaderUnavailable = false
        val command = try {
            withContext(Dispatchers.IO) { HanimeAnimeShaders.prepare(context, anime4kMode) }
        } catch (_: IOException) {
            MpvEngine.applyAnime4k(token, HanimeAnime4kMode.OFF, HanimeAnimeShaders.clearCommand())
            shaderUnavailable = true
            null
        }
        if (command != null && MpvEngine.owner === token) {
            if (!MpvEngine.applyAnime4k(token, anime4kMode, command) &&
                MpvEngine.owner === token
            ) {
                shaderUnavailable = true
            }
        }
    }
    LaunchedEffect(shaderUnavailable) {
        if (shaderUnavailable) {
            delay(5_000)
            shaderUnavailable = false
        }
    }
    LaunchedEffect(ready, loaded, url, keyframeSeekRequest?.id) {
        val request = keyframeSeekRequest ?: return@LaunchedEffect
        if (!ready || loaded != url || MpvEngine.owner !== token) return@LaunchedEffect
        MpvEngine.command(token, "seek", (request.positionMs / 1000.0).toString(), "absolute", "exact")
        position = request.positionMs / 1000.0
        currentOnKeyframeSeekHandled(request.id)
    }
    LaunchedEffect(ready, engineGeneration, url, reloadGeneration) {
        if (!ready || MpvEngine.owner !== token) return@LaunchedEffect
        if (loaded != url || loadedGeneration != engineGeneration ||
            loadedReloadGeneration != reloadGeneration
        ) {
            if (!MpvEngine.load(
                    token, url, position,
                    paused || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
                    speed.toDouble()
                )
            ) return@LaunchedEffect
            loaded = url
            loadedGeneration = engineGeneration
            loadedReloadGeneration = reloadGeneration
        }
        val stallWatchdog = MpvStallWatchdog()
        var elapsedMs = 0L
        val prepareTimeoutMs = options.networkTimeoutSeconds.coerceAtLeast(10) * 1_000L + 15_000L
        var reportedPlaying: Boolean? = null
        while (MpvEngine.owner === token) {
            delay(100)
            val state = MpvEngine.playback
            duration = state.durationSeconds
            position = state.positionSeconds
            playerVideoAspectRatio(state.videoWidth, state.videoHeight)?.let { videoAspectRatio = it }
            paused = state.paused
            if (reportedPlaying != !paused) {
                reportedPlaying = !paused
                currentOnPlayingChanged(!paused)
            }
            elapsedMs += 100L
            if (elapsedMs % 500L == 0L) currentOnPositionChanged((position * 1000.0).toLong())
            if (!resumeValidated && duration > 0.0) {
                resumeValidated = true
                if (videoResumePosition((position * 1000).toLong(), (duration * 1000).toLong()) == 0L &&
                    position > 0.0
                ) {
                    position = 0.0
                    prefs.edit().remove(code).apply()
                    MpvEngine.command(token, "seek", "0", "absolute", "exact")
                }
            }
            if (elapsedMs % 5_000L == 0L) save()
            val ended = state.ended
            if (ended && !looping && !advancedFromEnded) {
                advancedFromEnded = true
                paused = true
                prefs.edit().remove(code).apply()
                currentOnNextEpisode()
            } else if (!ended) advancedFromEnded = false
            val nowMs = android.os.SystemClock.elapsedRealtime()
            val stalledAfterLoad = duration > 0.0 && stallWatchdog.hasFailed(
                nowMs = nowMs,
                positionSeconds = position,
                cacheSeconds = state.cacheSeconds,
                paused = paused
            )
            if (!ended && (elapsedMs > prepareTimeoutMs && duration <= 0 ||
                    elapsedMs > 1_250L && state.idle ||
                    stalledAfterLoad)) {
                error = true
                break
            }
        }
    }
    LaunchedEffect(paused, controls, seeking, speedBoosted, indicator, gestureLocked) {
        if (controls && !gestureLocked && !paused && seeking == null && !speedBoosted && indicator == null) {
            delay(3500)
            controls = false
        }
    }
    val controlsVisible = controls && !gestureLocked
    val frame: @Composable () -> Unit = {
        DisposableEffect(Unit) {
            onDispose { restoreSpeed() }
        }
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("video-frame")) {
            AndroidView(factory = { SurfaceView(it).apply { holder.addCallback(callback) } },
                modifier = Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().testTag("video-gestures").videoPlayerGestures(
                    enabled = !error,
                    dragEnabled = ready && !speedBoosted && !gestureLocked,
                    durationMs = { (duration * 1000).toLong() },
                    positionMs = { (position * 1000).toLong() },
                     onTap = {
                         if (gestureLocked) {
                             controls = true
                             lockControlVisible = true
                         } else {
                             controls = !controls
                         }
                     },
                    onDoubleTap = {
                        if (!gestureLocked) {
                            togglePlaying()
                            controls = true
                        }
                    },
                    onLongPressStart = {
                        if (!gestureLocked && ready && !paused && !speedBoosted && MpvEngine.owner === token) {
                            speedBeforeBoost = MpvEngine.playback.speed
                            MpvEngine.setSpeed(token, speedBeforeBoost * options.longPressSpeedMultiplier)
                            speedBoosted = true
                        }
                    },
                    onLongPressEnd = { restoreSpeed() },
                    onSeek = {
                        if (!gestureLocked && ready && MpvEngine.owner === token) {
                            MpvEngine.command(token, "seek", (it / 1000.0).toString(), "absolute", "exact")
                            position = it / 1000.0
                        }
                    },
                    onIndicator = { indicator = it },
                    slideSensitivity = hanimeRealSlideSensitivity(options.slideSensitivity)
                )
            )
            if (fullscreen) {
                HanimeKeyframeCountdownOverlay(
                    positionMs = (position * 1_000.0).toLong(),
                    keyframes = keyframes,
                    remindAheadMs = options.countdownSeconds * 1_000,
                    showPrompt = options.showCountdownPrompt,
                    modifier = Modifier.align(Alignment.TopStart).padding(top = 80.dp, start = 12.dp)
                )
            }
            if (!controlsVisible && !paused && options.showBottomProgress && duration > 0.0) {
                LinearProgressIndicator(
                    progress = { (position / duration).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp)
                )
            }
            if (error) {
                Button(onClick = fallback, modifier = Modifier.align(Alignment.Center)) { Text("改用 Media3") }
            } else if (!gestureLocked && (controls || paused)) {
                IconButton(onClick = { fullscreen = !fullscreen },
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    Icon(if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        if (fullscreen) "退出全屏" else "全屏", tint = Color.White)
                }
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    IconButton(enabled = ready, onClick = {
                        if (MpvEngine.owner === token) {
                            prefs.edit().remove(code).apply()
                            MpvEngine.command(token, "seek", "0", "absolute")
                            MpvEngine.setPaused(token, false)
                            paused = false
                            advancedFromEnded = false
                        }
                    }) { Icon(Icons.Default.Replay, "从头播放", tint = Color.White) }
                    IconButton(enabled = ready, onClick = {
                        togglePlaying()
                    }) {
                        Icon(if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            if (paused) "播放 MPV" else "暂停 MPV", tint = Color.White)
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Slider(value = (seeking ?: position.toFloat()).coerceIn(0f, duration.toFloat().coerceAtLeast(1f)),
                        onValueChange = { seeking = it }, enabled = ready && duration > 0,
                        valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
                        onValueChangeFinished = {
                            seeking?.let { MpvEngine.command(token, "seek", it.toString(), "absolute", "exact") }
                            seeking = null
                        })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${position.toInt() / 60}:${(position.toInt() % 60).toString().padStart(2, '0')}",
                            color = Color.White, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.weight(1f))
                        MpvAnime4kMenu(mode = anime4kMode, onSelect = {
                            anime4kMode = it
                            writeHanimeAnime4kMode(context, it)
                        })
                        IconButton(onClick = {
                            looping = !looping
                            playbackSettings.edit().putBoolean("repeat_one", looping).apply()
                        }) {
                            Icon(Icons.Default.RepeatOne,
                                if (looping) "关闭单曲循环" else "开启单曲循环",
                                tint = if (looping) MaterialTheme.colorScheme.primary else Color.White)
                        }
                    }
                }
            }
            VideoGestureLockControl(
                fullscreen = fullscreen,
                locked = gestureLocked,
                visible = if (gestureLocked) lockControlVisible else controls,
                onToggle = {
                    gestureLocked = !gestureLocked
                    lockControlVisible = true
                },
                modifier = Modifier.align(Alignment.CenterEnd)
            )
            if (shaderUnavailable) {
                Text(
                    "画质增强暂不可用",
                    modifier = Modifier.align(Alignment.TopCenter)
                        .padding(horizontal = 56.dp, vertical = 12.dp)
                        .background(Color.Black.copy(alpha = 0.75f))
                        .padding(8.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            indicator?.let { current ->
                val label = when (current.type) {
                    VideoGestureType.SEEK -> "进度 ${current.value} / ${current.subtitle}"
                    VideoGestureType.VOLUME -> "音量 ${current.value}"
                    VideoGestureType.BRIGHTNESS -> "亮度 ${current.value}"
                }
                Text(label, Modifier.align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.78f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp), color = Color.White)
            }
        }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(videoAspectRatio ?: (16f / 9f))) {
        if (!fullscreen) frame()
    }
    if (fullscreen) Dialog(onDismissRequest = { fullscreen = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as DialogWindowProvider).window
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
        }
        frame()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MpvAnime4kMenu(mode: HanimeAnime4kMode, onSelect: (HanimeAnime4kMode) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
            tooltip = { PlainTooltip { Text("画质增强") } },
            state = rememberTooltipState()
        ) {
            IconButton(onClick = { expanded = true }) {
                Icon(
                    Icons.Default.HighQuality,
                    contentDescription = "画质增强",
                    tint = if (mode == HanimeAnime4kMode.OFF) Color.White else MaterialTheme.colorScheme.primary
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            HanimeAnime4kMode.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    leadingIcon = if (option == mode) {
                        { Icon(Icons.Default.Check, contentDescription = null) }
                    } else null,
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}
