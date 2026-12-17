package io.github.aedev.flow.data.recommendation.pulse

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Turns what the viewer does into [PulseState]. Pure: no Android, no clock, no storage, so every
 * rule here is covered by a plain unit test.
 */
internal object PulseLearning {
    private val TOPIC_SHARE = doubleArrayOf(1.0, 0.7, 0.5)

    fun epochDay(ms: Long): Int = (ms / PulseTuning.DAY_MS).toInt()

    /** Cards that scrolled into view. A channel shown often and never opened loses ground. */
    fun onImpressions(
        state: PulseState,
        shown: List<Pair<String, String>>,
        now: Long,
    ): PulseState {
        if (shown.isEmpty()) return state
        val channels = state.channels.toMutableMap()
        for ((id, name) in shown) {
            if (id.isBlank()) continue
            val c = channels[id] ?: PulseChannel(name = name)
            channels[id] = c.copy(name = name.ifBlank { c.name }, impressions = c.impressions + 1, lastSeenAt = now)
        }
        return state.copy(channels = pruneChannels(channels))
    }

    fun onEvent(
        state: PulseState,
        e: PulseEvent,
        now: Long,
    ): PulseState {
        val w = weight(e)
        val channels = state.channels.toMutableMap()
        if (e.channelId.isNotBlank()) channels[e.channelId] = updateChannel(channels[e.channelId], e, w, now)
        val topics = state.topics.toMutableMap()
        e.topics.take(TOPIC_SHARE.size).forEachIndexed { i, t ->
            if (t.isNotBlank()) topics[t] = updateTopic(topics[t], w * TOPIC_SHARE[i], now)
        }
        return state.copy(
            channels = pruneChannels(channels),
            topics = pruneTopics(topics, now),
            interactions = state.interactions + 1,
        )
    }

    internal fun weight(e: PulseEvent): Double =
        when (e.kind) {
            PulseKind.CLICK -> 0.4
            PulseKind.WATCHED -> {
                val p = e.percentWatched.coerceIn(0f, 1f).toDouble()
                val minutes = e.durationSec * p / 60.0
                if (p < 0.1) -0.4 else 0.3 + 1.2 * p + min(0.5, minutes / 20.0)
            }
            PulseKind.LIKED -> if (isFastLike(e)) 2.0 else 1.5
            PulseKind.SAVED -> 0.9
            PulseKind.SKIPPED -> -0.25
            PulseKind.DISLIKED -> -2.0
        }

    private fun isFastLike(e: PulseEvent): Boolean {
        val since = e.secondsSinceOpen ?: return false
        val limit = max(PulseTuning.FAST_LIKE_MIN_SECONDS.toDouble(), e.durationSec * PulseTuning.FAST_LIKE_FRACTION)
        return since <= limit
    }

    private fun updateChannel(
        old: PulseChannel?,
        e: PulseEvent,
        w: Double,
        now: Long,
    ): PulseChannel {
        var c = old ?: PulseChannel(name = e.channelName)
        c = c.copy(name = e.channelName.ifBlank { c.name })
        if (e.viewCount > 0) {
            val lv = log10(e.viewCount.toDouble() + 1)
            c = c.copy(logViews = if (c.logViews == 0.0) lv else c.logViews * 0.8 + lv * 0.2)
        }
        return when (e.kind) {
            PulseKind.CLICK -> {
                val quick = (e.secondsSinceShown ?: Long.MAX_VALUE) <= PulseTuning.QUICK_OPEN_SECONDS
                val day = epochDay(now)
                c.copy(
                    opens = c.opens + 1,
                    quickOpens = c.quickOpens + if (quick) 1 else 0,
                    lastOpenAt = now,
                    lastSeenAt = now,
                    openDays = (if (c.openDays.lastOrNull() == day) c.openDays else c.openDays + day).takeLast(PulseTuning.MAX_DAYS),
                )
            }
            PulseKind.WATCHED -> {
                val p = e.percentWatched.coerceIn(0f, 1f).toDouble()
                c.copy(
                    watchedMinutes = c.watchedMinutes + e.durationSec * p / 60.0,
                    engagement = (c.engagement * 0.8 + p * 0.2).coerceIn(0.0, 1.0),
                    bounces = c.bounces + if (p < 0.1) 1 else 0,
                )
            }
            PulseKind.LIKED -> c.copy(likes = c.likes + 1, fastLikes = c.fastLikes + if (isFastLike(e)) 1 else 0)
            PulseKind.SAVED -> c
            PulseKind.SKIPPED -> c.copy(bounces = c.bounces + 1)
            PulseKind.DISLIKED -> c.copy(bounces = c.bounces + 2, engagement = (c.engagement * 0.7).coerceIn(0.0, 1.0))
        }
    }

    private fun updateTopic(
        old: PulseTopic?,
        w: Double,
        now: Long,
    ): PulseTopic {
        val t = old ?: PulseTopic(slowAt = now, fastAt = now)
        val slow = decay(t.slow, t.slowAt, now, PulseTuning.SLOW_HALF_LIFE_DAYS * PulseTuning.DAY_MS) + w * 0.35
        val fast = decay(t.fast, t.fastAt, now, PulseTuning.FAST_HALF_LIFE_HOURS * PulseTuning.HOUR_MS) + w
        val day = epochDay(now)
        val days = if (w > 0 && t.days.lastOrNull() != day) (t.days + day).takeLast(PulseTuning.MAX_DAYS) else t.days
        return PulseTopic(slow = slow.coerceIn(-6.0, 12.0), slowAt = now, fast = fast.coerceIn(-6.0, 6.0), fastAt = now, days = days)
    }

    internal fun decay(
        value: Double,
        at: Long,
        now: Long,
        halfLifeMs: Double,
    ): Double {
        if (value == 0.0) return 0.0
        val dt = (now - at).coerceAtLeast(0L).toDouble()
        return value * 0.5.pow(dt / halfLifeMs)
    }

    private fun pruneChannels(channels: MutableMap<String, PulseChannel>): Map<String, PulseChannel> {
        if (channels.size <= PulseTuning.MAX_CHANNELS) return channels
        val keep = channels.entries.sortedByDescending { it.value.lastSeenAt }.take(PulseTuning.MAX_CHANNELS - 100)
        return keep.associate { it.key to it.value }
    }

    private fun pruneTopics(
        topics: MutableMap<String, PulseTopic>,
        now: Long,
    ): Map<String, PulseTopic> {
        if (topics.size <= PulseTuning.MAX_TOPICS) return topics
        val keep =
            topics.entries
                .sortedByDescending { kotlin.math.abs(decay(it.value.slow, it.value.slowAt, now, PulseTuning.SLOW_HALF_LIFE_DAYS * PulseTuning.DAY_MS)) }
                .take(PulseTuning.MAX_TOPICS - 200)
        return keep.associate { it.key to it.value }
    }
}
