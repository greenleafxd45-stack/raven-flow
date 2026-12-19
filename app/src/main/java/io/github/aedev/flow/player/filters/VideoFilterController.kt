package io.github.aedev.flow.player.filters

import android.content.Context
import android.os.Handler
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.github.aedev.flow.data.local.PlayerPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The picture filter the viewer has set, the presets they saved, and the wiring that puts the filter on
 * the player. The GPU pass is only attached while a filter is actually in use, so a neutral picture costs
 * nothing.
 */
object VideoFilterController {
    private const val TAG = "VideoFilterController"
    private const val SAVE_DELAY_MS = 600L
    private const val MAX_PRESETS = 40
    private const val MAX_EVENTS = 40

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(VideoFilterParams())
    val state: StateFlow<VideoFilterParams> = _state.asStateFlow()

    private val _customPresets = MutableStateFlow<List<VideoFilterPreset>>(emptyList())
    val customPresets: StateFlow<List<VideoFilterPreset>> = _customPresets.asStateFlow()

    /** Read by the shader on every frame. */
    @Volatile
    var live: VideoFilterParams = VideoFilterParams()
        private set

    @Volatile private var loaded = false
    private var saveJob: Job? = null

    private val events = ArrayDeque<String>()

    private fun note(message: String) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
        synchronized(events) {
            events.addLast("$stamp $message")
            while (events.size > MAX_EVENTS) events.removeFirst()
        }
    }

    /** The filter's state and its last few events, for the diagnostics report. */
    fun diagnosticsText(): String =
        buildString {
            val p = state.value
            appendLine("Raven Flow picture filters:")
            appendLine(
                "active=${!p.isNeutral} brightness=${p.brightness} contrast=${p.contrast} saturation=${p.saturation} hue=${p.hue} " +
                    "gamma=${p.gamma} sharpness=${p.sharpness} temperature=${p.temperature} tint=${p.tint} grade=${p.grade} " +
                    "vignette=${p.vignette} presets=${_customPresets.value.size}",
            )
            synchronized(events) { events.forEach { appendLine(it) } }
        }

    /** Loads what was saved the last time, once. */
    suspend fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = PlayerPreferences(context.applicationContext)
        try {
            prefs.videoFilterParams.first()?.let { text ->
                runCatching { json.decodeFromString(VideoFilterParams.serializer(), text) }.getOrNull()?.let { set(it, persist = null) }
            }
            prefs.videoFilterPresets.first()?.let { text ->
                runCatching { json.decodeFromString(ListSerializer(VideoFilterPreset.serializer()), text) }
                    .getOrNull()
                    ?.let { _customPresets.value = it }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load video filters", e)
        }
        loaded = true
    }

    /** Applies [params] to the picture now and remembers them. */
    fun update(
        context: Context,
        params: VideoFilterParams,
    ) = set(params, persist = context.applicationContext)

    fun reset(context: Context) = update(context, VideoFilterParams())

    fun savePreset(
        context: Context,
        name: String,
    ) {
        val clean = name.trim().take(40)
        if (clean.isEmpty()) return
        val others = _customPresets.value.filterNot { it.name.equals(clean, ignoreCase = true) }
        val next = (others + VideoFilterPreset(clean, _state.value)).takeLast(MAX_PRESETS)
        _customPresets.value = next
        persistPresets(context.applicationContext, next)
    }

    fun deletePreset(
        context: Context,
        name: String,
    ) {
        val next = _customPresets.value.filterNot { it.name == name }
        _customPresets.value = next
        persistPresets(context.applicationContext, next)
    }

    private fun set(
        params: VideoFilterParams,
        persist: Context?,
    ) {
        live = params
        _state.value = params
        if (persist == null) return
        saveJob?.cancel()
        saveJob =
            scope.launch {
                delay(SAVE_DELAY_MS)
                try {
                    PlayerPreferences(persist).setVideoFilterParams(json.encodeToString(VideoFilterParams.serializer(), params))
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to save video filters", e)
                }
            }
    }

    private fun persistPresets(
        context: Context,
        presets: List<VideoFilterPreset>,
    ) {
        scope.launch {
            try {
                PlayerPreferences(context).setVideoFilterPresets(json.encodeToString(ListSerializer(VideoFilterPreset.serializer()), presets))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save video filter presets", e)
            }
        }
    }

    /**
     * Keeps [player]'s video effects in step with the filter: the GPU pass is added when a filter is set
     * and dropped when the picture is back to neutral. Cancel the returned job when the player goes.
     */
    @OptIn(UnstableApi::class)
    fun attach(
        context: Context,
        player: ExoPlayer,
        scope: CoroutineScope,
    ): Job =
        scope.launch {
            ensureLoaded(context)
            val handler = Handler(player.applicationLooper)
            // If the GPU pass ever fails, drop the filter and keep the video playing rather than stopping it.
            val guard =
                object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        if (state.value.isNeutral) return
                        val fromFilter = generateSequence<Throwable>(error) { it.cause }.any { it is VideoFrameProcessingException }
                        if (!fromFilter) return
                        Log.e(TAG, "The video filter failed on this device; turning it off", error)
                        note("GPU filter failed (${error.errorCodeName}); filter turned off")
                        set(VideoFilterParams(), persist = context.applicationContext)
                        player.setVideoEffects(emptyList())
                        player.prepare()
                    }
                }
            handler.post { player.addListener(guard) }
            // Any call to setVideoEffects, even with an empty list, moves the player onto Media3's separate
            // effects pipeline for good. So a picture that was never filtered is never touched: the player
            // keeps its normal path, with its normal zoom and fit, until a filter is actually switched on.
            var engaged = false
            try {
                state
                    .map { !it.isNeutral }
                    .distinctUntilChanged()
                    .collect { active ->
                        if (active || engaged) {
                            engaged = true
                            note("effects ${if (active) "on" else "off"}")
                            handler.post {
                                try {
                                    player.setVideoEffects(if (active) listOf(VideoFilterEffect()) else emptyList())
                                } catch (e: Exception) {
                                    Log.e(TAG, "Failed to set video effects; playing without the filter", e)
                                }
                            }
                        }
                    }
            } finally {
                handler.post { player.removeListener(guard) }
            }
        }
}
