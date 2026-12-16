package io.github.aedev.flow.data.recommendation.pulse

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.InteractionType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * Raven Pulse: an optional second way to order Home. It learns from what the viewer does, keeps that on
 * this device in the running profile's own file, and, when switched on, re-orders the engine's feed and
 * tells the cards which videos it moved so they can be marked.
 */
internal object PulseTracker {
    private const val TAG = "PulseTracker"
    private const val SAVE_DELAY_MS = 4_000L
    private const val MAX_REMEMBERED_VIDEOS = 600
    private const val MAX_MARKS = 600

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    @Volatile private var appContext: Context? = null

    @Volatile private var state = PulseState()

    @Volatile private var loaded = false

    @Volatile var enabled: Boolean = false
        private set

    private var store: DataStore<PulseState>? = null
    private var saveJob: Job? = null

    /** Videos Pulse has been handed, so impressions that arrive as bare ids can be credited to a channel. */
    private val known = LinkedHashMap<String, Video>()
    private val shownAt = LinkedHashMap<String, Long>()
    private val openedAt = LinkedHashMap<String, Long>()

    private val _marks = MutableStateFlow<Map<String, PulseReason>>(emptyMap())

    /** Videos Pulse promoted or added, with the reason; the Home cards read this to draw their marker. */
    val marks: StateFlow<Map<String, PulseReason>> = _marks.asStateFlow()

    private object PulseSerializer : Serializer<PulseState> {
        override val defaultValue: PulseState = PulseState()

        override suspend fun readFrom(input: InputStream): PulseState =
            try {
                val text = input.bufferedReader().readText()
                if (text.isBlank()) defaultValue else Json { ignoreUnknownKeys = true }.decodeFromString<PulseState>(text)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read Pulse memory", e)
                defaultValue
            }

        override suspend fun writeTo(
            t: PulseState,
            output: OutputStream,
        ) {
            output.write(Json.encodeToString(t).toByteArray())
        }
    }

    /** Safe to call often; the first call starts watching the switch and loads what was learned. */
    fun attach(context: Context) {
        if (appContext != null) return
        synchronized(this) {
            if (appContext != null) return
            val app = context.applicationContext
            appContext = app
            store =
                DataStoreFactory.create(
                    serializer = PulseSerializer,
                    produceFile = { ProfileFiles.dataStore(app, StoreScope.PROFILE_PRIVATE, "flow_pulse_v1.json") },
                )
            scope.launch {
                try {
                    PlayerPreferences(app).pulseFeed.collect { enabled = it }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to watch the Pulse switch", e)
                }
            }
        }
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        mutex.withLock {
            if (loaded) return
            try {
                state = store?.data?.first() ?: PulseState()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load Pulse memory", e)
            }
            loaded = true
        }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob =
            scope.launch {
                delay(SAVE_DELAY_MS)
                try {
                    val snapshot = mutex.withLock { state }
                    store?.updateData { snapshot }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to save Pulse memory", e)
                }
            }
    }

    private fun <K, V> LinkedHashMap<K, V>.remember(
        key: K,
        value: V,
        limit: Int,
    ) {
        remove(key)
        put(key, value)
        while (size > limit) remove(keys.first())
    }

    /** Learns from one thing the viewer did. Runs off the caller's thread. */
    fun onInteraction(
        context: Context,
        video: Video,
        type: InteractionType,
        percentWatched: Float,
        topicsOf: suspend (Video) -> List<String>,
    ) {
        attach(context)
        scope.launch {
            try {
                ensureLoaded()
                val now = System.currentTimeMillis()
                val kind =
                    when (type) {
                        InteractionType.CLICK -> PulseKind.CLICK
                        InteractionType.LIKED -> PulseKind.LIKED
                        InteractionType.WATCHED -> PulseKind.WATCHED
                        InteractionType.SKIPPED -> PulseKind.SKIPPED
                        InteractionType.DISLIKED -> PulseKind.DISLIKED
                        InteractionType.SAVED -> PulseKind.SAVED
                    }
                val topics = runCatching { topicsOf(video) }.getOrDefault(emptyList())
                val event =
                    mutex.withLock {
                        val shown = shownAt[video.id]
                        val opened = openedAt[video.id]
                        if (kind == PulseKind.CLICK) openedAt.remember(video.id, now, MAX_REMEMBERED_VIDEOS)
                        PulseEvent(
                            kind = kind,
                            channelId = video.channelId,
                            channelName = video.channelName,
                            topics = topics,
                            percentWatched = percentWatched,
                            durationSec = video.duration,
                            viewCount = video.viewCount,
                            secondsSinceShown = shown?.let { (now - it) / 1000 },
                            secondsSinceOpen = opened?.let { (now - it) / 1000 },
                        )
                    }
                mutex.withLock { state = PulseLearning.onEvent(state, event, now) }
                scheduleSave()
            } catch (e: Exception) {
                Log.e(TAG, "Pulse failed to learn from an interaction", e)
            }
        }
    }

    /** Cards that came into view, as bare ids; each is credited once to the channel it belongs to. */
    fun onImpressions(
        context: Context,
        ids: List<String>,
    ) {
        attach(context)
        scope.launch {
            try {
                ensureLoaded()
                val now = System.currentTimeMillis()
                val shown =
                    mutex.withLock {
                        ids.mapNotNull { id ->
                            val video = known[id] ?: return@mapNotNull null
                            if (shownAt.containsKey(id)) return@mapNotNull null
                            shownAt.remember(id, now, MAX_REMEMBERED_VIDEOS)
                            video.channelId to video.channelName
                        }
                    }
                if (shown.isEmpty()) return@launch
                mutex.withLock { state = PulseLearning.onImpressions(state, shown, now) }
                scheduleSave()
            } catch (e: Exception) {
                Log.e(TAG, "Pulse failed to record impressions", e)
            }
        }
    }

    /**
     * Pulse's order for [engineOrdered], the engine's own result. Returns it untouched when the switch is
     * off, while Pulse is still warming up, or if anything goes wrong.
     */
    suspend fun rerank(
        context: Context,
        engineOrdered: List<Video>,
        topicsOf: suspend (Video) -> List<String>,
    ): List<Video> {
        attach(context)
        if (engineOrdered.size < 3) return engineOrdered
        return try {
            ensureLoaded()
            mutex.withLock { engineOrdered.forEach { known.remember(it.id, it, MAX_REMEMBERED_VIDEOS) } }
            if (!enabled) return engineOrdered
            val items =
                engineOrdered.mapIndexed { pos, v ->
                    PulseItem(
                        id = v.id,
                        channelId = v.channelId,
                        viewCount = v.viewCount,
                        likeCount = v.likeCount,
                        topics = runCatching { topicsOf(v) }.getOrDefault(emptyList()),
                        enginePos = pos,
                    )
                }
            val result = PulseRanking.rank(mutex.withLock { state }, items, System.currentTimeMillis())
            val byId = engineOrdered.associateBy { it.id }
            publishMarks(engineOrdered.map { it.id }, result.reasons)
            result.order.mapNotNull { byId[it] }.takeIf { it.size == engineOrdered.size } ?: engineOrdered
        } catch (e: Exception) {
            Log.e(TAG, "Pulse failed to re-rank; using the engine order", e)
            engineOrdered
        }
    }

    private fun publishMarks(
        rankedIds: List<String>,
        reasons: Map<String, PulseReason>,
    ) {
        val merged = LinkedHashMap(_marks.value)
        rankedIds.forEach { merged.remove(it) }
        merged.putAll(reasons)
        while (merged.size > MAX_MARKS) merged.remove(merged.keys.first())
        _marks.value = merged
    }

    /** What Pulse learned, for the master backup; null when it has learned nothing yet. */
    fun exportBytes(context: Context): ByteArray? {
        attach(context)
        return runBlocking {
            ensureLoaded()
            val snapshot = mutex.withLock { state }
            if (snapshot.interactions == 0 && snapshot.channels.isEmpty()) {
                null
            } else {
                Json.encodeToString(snapshot).toByteArray()
            }
        }
    }

    /** Puts back what a master backup held; what Pulse had learned since is replaced. */
    suspend fun importBytes(
        context: Context,
        bytes: ByteArray,
    ) {
        attach(context)
        val restored =
            try {
                Json { ignoreUnknownKeys = true }.decodeFromString<PulseState>(bytes.decodeToString())
            } catch (e: Exception) {
                Log.e(TAG, "Pulse memory in the backup could not be read", e)
                return
            }
        ensureLoaded()
        mutex.withLock { state = restored }
        try {
            store?.updateData { restored }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save restored Pulse memory", e)
        }
    }

    /** Clears what Pulse learned for this profile. */
    suspend fun reset() {
        mutex.withLock { state = PulseState() }
        known.clear()
        shownAt.clear()
        openedAt.clear()
        _marks.value = emptyMap()
        try {
            store?.updateData { PulseState() }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear Pulse memory", e)
        }
    }
}
