package io.github.aedev.flow.data.recommendation.pulse

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.tanh

/**
 * Re-orders a feed by what the viewer actually does, and says which videos it moved.
 *
 * Three rules keep it from turning the feed into an echo:
 *  - a topic only counts as an interest once it has been engaged with on several different days, so a
 *    one-evening binge stays a small, short-lived nudge;
 *  - no topic fills more than a few slots in any short stretch, and a channel never repeats back to back;
 *  - every few slots go to small or medium channels that match what the viewer likes, and channels the
 *    viewer used to open but has not for weeks are brought back.
 */
internal object PulseRanking {
    private data class Scored(
        val item: PulseItem,
        val base: Double,
        val topicAff: Double,
        val revival: Double,
        val size: PulseSize,
        val primaryTopic: String?,
        /** Slots this video's topic may take in one window: few for a passing curiosity, more for an established interest. */
        val topicCap: Int,
    )

    fun topicStrength(
        t: PulseTopic?,
        now: Long,
    ): Double {
        if (t == null) return 0.0
        val slow = PulseLearning.decay(t.slow, t.slowAt, now, PulseTuning.SLOW_HALF_LIFE_DAYS * PulseTuning.DAY_MS)
        val fast = PulseLearning.decay(t.fast, t.fastAt, now, PulseTuning.FAST_HALF_LIFE_HOURS * PulseTuning.HOUR_MS)
        val depth = depthOf(t, now)
        val slowPart = tanh(slow) * (if (slow > 0) 0.1 + 0.9 * depth else 1.0)
        val fastPart = tanh(fast) * (if (fast > 0) 0.2 + 0.8 * depth else 1.0)
        return (0.65 * slowPart + 0.35 * fastPart).coerceIn(-1.0, 1.0)
    }

    /** 0 when a topic was engaged with on a single day, 1 once it spans four or more recent days. */
    fun depthOf(
        t: PulseTopic?,
        now: Long,
    ): Double {
        if (t == null) return 0.0
        val today = PulseLearning.epochDay(now)
        val recentDays = t.days.count { today - it <= 45 }
        return ((recentDays - 1) / 3.0).coerceIn(0.0, 1.0)
    }

    fun channelAffinity(c: PulseChannel?): Double {
        if (c == null) return 0.0
        if (c.bounces >= 3 && c.bounces > c.opens * 0.6) return -0.3
        val loyalty = 1 - exp(-c.opens / 4.0)
        val speed = (c.quickOpens + c.fastLikes).toDouble() / (c.opens + c.likes + 1)
        val ctr = min(1.0, (c.opens + 1.0) / (c.impressions + 6.0) * 4.0)
        return loyalty * (0.5 * c.engagement + 0.25 * speed + 0.25 * ctr)
    }

    fun revival(
        c: PulseChannel?,
        now: Long,
    ): Double {
        if (c == null || c.opens < 2 || c.lastOpenAt == 0L) return 0.0
        val away = (now - c.lastOpenAt) / PulseTuning.DAY_MS.toDouble()
        if (away < PulseTuning.FORGOTTEN_AFTER_DAYS) return 0.0
        val span = (PulseTuning.FORGOTTEN_FULL_AFTER_DAYS - PulseTuning.FORGOTTEN_AFTER_DAYS).toDouble()
        val ramp = ((away - PulseTuning.FORGOTTEN_AFTER_DAYS) / span).coerceIn(0.0, 1.0)
        val worth = (1 - exp(-c.opens / 4.0)) * c.engagement
        return ramp * worth
    }

    fun sizeOf(
        c: PulseChannel?,
        viewCount: Long,
    ): PulseSize {
        val lv =
            when {
                c != null && c.logViews > 0 -> c.logViews
                viewCount > 0 -> log10(viewCount.toDouble() + 1)
                else -> return PulseSize.MEDIUM
            }
        return when {
            lv < PulseTuning.SMALL_BELOW -> PulseSize.SMALL
            lv < PulseTuning.MEDIUM_BELOW -> PulseSize.MEDIUM
            else -> PulseSize.LARGE
        }
    }

    fun rank(
        state: PulseState,
        items: List<PulseItem>,
        now: Long,
    ): PulseResult {
        val untouched = PulseResult(items.sortedBy { it.enginePos }.map { it.id }, emptyMap())
        if (items.size < 3 || state.interactions < PulseTuning.WARMUP_INTERACTIONS) return untouched

        val n = items.size.toDouble()
        val scored =
            items.map { item ->
                val strengths = item.topics.map { it to topicStrength(state.topics[it], now) }
                val best = strengths.maxByOrNull { it.second }
                val topicAff =
                    if (strengths.isEmpty()) {
                        0.0
                    } else {
                        val top = strengths.map { it.second }.sortedDescending().take(3)
                        0.6 * top.first() + 0.4 * top.average()
                    }
                val channel = state.channels[item.channelId]
                val chan = channelAffinity(channel)
                val rev = revival(channel, now)
                val size = sizeOf(channel, item.viewCount)
                val gate = if (topicAff > 0.1) 1.0 else 0.0
                val tier =
                    when (size) {
                        PulseSize.SMALL -> 0.25 * gate
                        PulseSize.MEDIUM -> 0.15 * gate
                        PulseSize.LARGE -> 0.0
                    }
                val likeRatio = if (item.viewCount > 200) min(1.0, item.likeCount.toDouble() / item.viewCount * 20.0) else 0.0
                val quality = if (size != PulseSize.LARGE) 0.1 * likeRatio * gate else 0.0
                val prior = 0.12 * (1.0 - item.enginePos / n)
                val base = topicAff + 0.9 * chan + 0.5 * rev + tier + quality + prior
                val primary = best?.takeIf { it.second > 0.05 }?.first
                val cap = if (depthOf(primary?.let { state.topics[it] }, now) >= 0.67) PulseTuning.TOPIC_WINDOW_MAX else PulseTuning.CURIOUS_TOPIC_WINDOW_MAX
                Scored(item, base, topicAff, rev, size, primary, cap)
            }

        val remaining = scored.toMutableList()
        val picked = ArrayList<Scored>(scored.size)
        while (remaining.isNotEmpty()) {
            val slot = picked.size
            val recentTopics = picked.takeLast(PulseTuning.TOPIC_WINDOW).mapNotNull { it.primaryTopic }
            val recentChannels = picked.takeLast(PulseTuning.CHANNEL_WINDOW).map { it.item.channelId }
            fun adjusted(s: Scored): Double {
                val topicHits = if (s.primaryTopic == null) 0 else recentTopics.count { it == s.primaryTopic }
                val topicPenalty = if (topicHits >= s.topicCap) 10.0 else 0.2 * topicHits
                val chanHits = recentChannels.count { it == s.item.channelId }
                val chanPenalty = if (picked.lastOrNull()?.item?.channelId == s.item.channelId) 10.0 else 0.5 * chanHits
                return s.base - topicPenalty - chanPenalty
            }
            // A hard penalty (10.0) means the pick would repeat a channel or overfill a topic.
            fun blocked(s: Scored): Boolean = adjusted(s) <= s.base - 9.0
            val discoverySlot = slot % PulseTuning.DISCOVERY_EVERY == PulseTuning.DISCOVERY_EVERY - 1
            val choice =
                (
                    if (discoverySlot) {
                        remaining
                            .filter { it.size != PulseSize.LARGE && it.topicAff > 0.1 && !blocked(it) }
                            .maxByOrNull { adjusted(it) }
                    } else {
                        null
                    }
                ) ?: remaining.maxByOrNull { adjusted(it) }!!
            remaining.remove(choice)
            picked.add(choice)
        }

        val reasons = HashMap<String, PulseReason>()
        picked.forEachIndexed { pos, s ->
            val promoted = pos < s.item.enginePos - 2
            when {
                s.revival > 0.15 -> reasons[s.item.id] = PulseReason.REVIVAL
                s.size != PulseSize.LARGE && s.topicAff > 0.1 && (promoted || pos % PulseTuning.DISCOVERY_EVERY == PulseTuning.DISCOVERY_EVERY - 1) ->
                    reasons[s.item.id] = PulseReason.DISCOVERY
                promoted && s.topicAff > 0.1 -> reasons[s.item.id] = PulseReason.AFFINITY
            }
        }
        return PulseResult(picked.map { it.item.id }, reasons)
    }
}
