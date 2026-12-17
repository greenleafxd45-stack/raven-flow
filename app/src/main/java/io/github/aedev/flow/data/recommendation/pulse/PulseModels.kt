package io.github.aedev.flow.data.recommendation.pulse

import kotlinx.serialization.Serializable

/** Why Pulse put a video where it is; drives the marker on the card. */
enum class PulseReason { AFFINITY, REVIVAL, DISCOVERY }

enum class PulseSize { SMALL, MEDIUM, LARGE }

enum class PulseKind { CLICK, WATCHED, LIKED, SAVED, SKIPPED, DISLIKED }

/** What Pulse remembers about one channel. Counts only; no titles or thumbnails are kept. */
@Serializable
data class PulseChannel(
    val name: String = "",
    val impressions: Int = 0,
    val opens: Int = 0,
    /** Opens that came within seconds of the card being shown. */
    val quickOpens: Int = 0,
    val likes: Int = 0,
    /** Likes given early in the video. */
    val fastLikes: Int = 0,
    /** Videos left within the first tenth. */
    val bounces: Int = 0,
    val watchedMinutes: Double = 0.0,
    /** Moving average of how much of each video gets watched, 0..1. */
    val engagement: Double = 0.5,
    /** Moving average of log10(views) over the channel's videos, to tell small from big channels. */
    val logViews: Double = 0.0,
    val lastOpenAt: Long = 0L,
    val lastSeenAt: Long = 0L,
    /** Distinct epoch days with an open, newest last, capped. */
    val openDays: List<Int> = emptyList(),
)

/** A long-term and a short-term score per topic, plus the distinct days it was engaged with. */
@Serializable
data class PulseTopic(
    val slow: Double = 0.0,
    val slowAt: Long = 0L,
    val fast: Double = 0.0,
    val fastAt: Long = 0L,
    val days: List<Int> = emptyList(),
)

@Serializable
data class PulseState(
    val channels: Map<String, PulseChannel> = emptyMap(),
    val topics: Map<String, PulseTopic> = emptyMap(),
    val interactions: Int = 0,
)

/** One thing the viewer did, already reduced to what Pulse needs. */
data class PulseEvent(
    val kind: PulseKind,
    val channelId: String,
    val channelName: String,
    val topics: List<String>,
    val percentWatched: Float = 0f,
    val durationSec: Int = 0,
    val viewCount: Long = 0L,
    /** Seconds between the card being shown and this click, when known. */
    val secondsSinceShown: Long? = null,
    /** Seconds between the video being opened and this event, when known. */
    val secondsSinceOpen: Long? = null,
)

/** A feed candidate, reduced to what ranking needs. */
data class PulseItem(
    val id: String,
    val channelId: String,
    val viewCount: Long,
    val likeCount: Long,
    val topics: List<String>,
    /** Position in the engine's own order, 0 first. */
    val enginePos: Int,
)

data class PulseResult(
    /** Candidate ids in Pulse order. */
    val order: List<String>,
    /** Only videos Pulse promoted or added carry a reason. */
    val reasons: Map<String, PulseReason>,
)

internal object PulseTuning {
    const val DAY_MS = 86_400_000L
    const val HOUR_MS = 3_600_000L

    const val SLOW_HALF_LIFE_DAYS = 45.0
    const val FAST_HALF_LIFE_HOURS = 12.0

    /** Interactions before Pulse trusts itself; below this the engine's order stands. */
    const val WARMUP_INTERACTIONS = 12

    const val QUICK_OPEN_SECONDS = 8L
    const val FAST_LIKE_MIN_SECONDS = 45L
    const val FAST_LIKE_FRACTION = 0.25

    const val MAX_CHANNELS = 800
    const val MAX_TOPICS = 1200
    const val MAX_DAYS = 60

    /** Days a channel must have gone unopened before it counts as forgotten. */
    const val FORGOTTEN_AFTER_DAYS = 21
    const val FORGOTTEN_FULL_AFTER_DAYS = 75

    /** Log10 view boundaries: about 20 thousand and about 300 thousand views. */
    const val SMALL_BELOW = 4.3
    const val MEDIUM_BELOW = 5.5

    const val TOPIC_WINDOW = 8
    const val TOPIC_WINDOW_MAX = 4

    /** A topic that is not yet an established interest gets this many slots per window. */
    const val CURIOUS_TOPIC_WINDOW_MAX = 1
    const val CHANNEL_WINDOW = 12
    const val DISCOVERY_EVERY = 4
}
