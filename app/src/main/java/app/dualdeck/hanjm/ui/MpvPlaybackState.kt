/*
 * Adapted from Han1meViewer MpvKernel.kt, Apache-2.0.
 * Property callbacks cache values without synchronous JNI reads on the UI thread.
 */
package app.dualdeck.hanjm.ui

import `is`.xyz.mpv.MPVLib
import `is`.xyz.mpv.MPVNode

internal class MpvPlaybackState : MPVLib.EventObserver {
    @Volatile var mediaPath: String? = null
        private set
    @Volatile var positionSeconds = 0.0
        private set
    @Volatile var durationSeconds = 0.0
        private set
    @Volatile var cacheSeconds = 0.0
        private set
    @Volatile var speed = 1.0
        private set
    @Volatile var paused = true
        private set
    @Volatile var ended = false
        private set
    @Volatile var idle = false
        private set
    @Volatile var videoWidth = 0
        private set
    @Volatile var videoHeight = 0
        private set
    @Volatile var shaderFiles: List<String> = emptyList()
        private set
    @Volatile private var ignoreShaderUpdates = false
    @Volatile var renderedFrameEvents = 0L
        private set

    fun observe() {
        for (name in listOf("time-pos", "duration", "demuxer-cache-duration", "speed")) {
            MPVLib.observeProperty(name, MPVLib.mpvFormat.MPV_FORMAT_DOUBLE)
        }
        for (name in listOf("pause", "eof-reached", "idle-active")) {
            MPVLib.observeProperty(name, MPVLib.mpvFormat.MPV_FORMAT_FLAG)
        }
        for (name in listOf("video-params/w", "video-params/h")) {
            MPVLib.observeProperty(name, MPVLib.mpvFormat.MPV_FORMAT_INT64)
        }
        MPVLib.observeProperty("path", MPVLib.mpvFormat.MPV_FORMAT_STRING)
        MPVLib.observeProperty("glsl-shaders", MPVLib.mpvFormat.MPV_FORMAT_NODE)
    }

    fun prepareForLoad(startSeconds: Double) {
        mediaPath = null
        positionSeconds = startSeconds
        durationSeconds = 0.0
        cacheSeconds = 0.0
        ended = false
        idle = false
        videoWidth = 0
        videoHeight = 0
        renderedFrameEvents = 0
    }

    fun clearShaderState() {
        ignoreShaderUpdates = true
        shaderFiles = emptyList()
    }

    fun acceptShaderUpdates() {
        ignoreShaderUpdates = false
    }

    override fun eventProperty(property: String) = Unit

    override fun eventProperty(property: String, value: Double) {
        if (!value.isFinite()) return
        when (property) {
            "time-pos" -> if (value >= 0.0) positionSeconds = value
            "duration" -> if (value >= 0.0) durationSeconds = value
            "demuxer-cache-duration" -> if (value >= 0.0) cacheSeconds = value
            "speed" -> if (value > 0.0) speed = value
        }
    }

    override fun eventProperty(property: String, value: Long) {
        when (property) {
            "video-params/w" -> videoWidth = value.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
            "video-params/h" -> videoHeight = value.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        when (property) {
            "pause" -> paused = value
            "eof-reached" -> ended = value
            "idle-active" -> idle = value
        }
    }

    override fun eventProperty(property: String, value: String) {
        if (property == "path") mediaPath = value
    }

    override fun eventProperty(property: String, value: MPVNode) {
        if (property == "glsl-shaders") {
            val files = value.asArray()?.mapNotNull { it.asString() }.orEmpty()
            if (ignoreShaderUpdates && files.isNotEmpty()) return
            if (files.isEmpty()) ignoreShaderUpdates = false
            shaderFiles = files
        }
    }

    override fun event(eventId: Int) {
        // TICK is emitted while frames are being rendered, including after a
        // pause/resume toggle. PLAYBACK_RESTART covers the first frame after
        // a new load.
        if (eventId == MPVLib.mpvEventId.MPV_EVENT_PLAYBACK_RESTART ||
            eventId == MPVLib.mpvEventId.MPV_EVENT_TICK
        ) {
            renderedFrameEvents++
        }
    }
}
