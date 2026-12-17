package io.github.aedev.flow.data.recommendation.pulse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Raven Pulse: what it learns from, and the rules that stop one topic from taking over Home. */
class PulseRankingTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    private fun event(
        kind: PulseKind,
        channel: String,
        topic: String,
        watched: Float = 0f,
        views: Long = 50_000,
    ) = PulseEvent(
        kind = kind,
        channelId = channel,
        channelName = channel,
        topics = listOf(topic),
        percentWatched = watched,
        durationSec = 600,
        viewCount = views,
        secondsSinceShown = 3,
        secondsSinceOpen = 20,
    )

    private fun learn(
        state: PulseState,
        event: PulseEvent,
        at: Long,
    ) = PulseLearning.onEvent(state, event, at)

    /** Twenty days of guitar, then one evening of cooking. */
    private fun guitarWithCookingBinge(): PulseState {
        var s = PulseState()
        for (d in 30 downTo 11) {
            val at = now - d * day
            s = learn(s, event(PulseKind.CLICK, "G1", "guitar"), at)
            s = learn(s, event(PulseKind.WATCHED, "G1", "guitar", 0.9f), at)
            s = learn(s, event(PulseKind.LIKED, "G2", "guitar"), at)
        }
        for (i in 1..6) {
            val at = now - 3 * 3_600_000L
            s = learn(s, event(PulseKind.CLICK, "C$i", "cooking"), at)
            s = learn(s, event(PulseKind.WATCHED, "C$i", "cooking", 0.8f), at)
        }
        return s
    }

    private fun feed(): List<PulseItem> {
        var pos = 0
        return (1..10).map { PulseItem("cook$it", "CC$it", 100_000, 3000, listOf("cooking"), pos++) } +
            (1..10).map { PulseItem("gtr$it", "GG$it", 100_000, 3000, listOf("guitar"), pos++) } +
            (1..10).map { PulseItem("oth$it", "OO$it", 100_000, 3000, listOf("gardening"), pos++) }
    }

    @Test
    fun `one evening on a topic does not take over the top of the feed`() {
        val top = PulseRanking.rank(guitarWithCookingBinge(), feed(), now).order.take(10)

        assertThat(top.count { it.startsWith("cook") }).isAtMost(3)
        assertThat(top.count { it.startsWith("gtr") }).isAtLeast(5)
    }

    @Test
    fun `an established topic fills at most four of eight and a passing one at most one`() {
        val first20 = PulseRanking.rank(guitarWithCookingBinge(), feed(), now).order.take(20)

        for (i in 0..first20.size - 8) {
            val window = first20.subList(i, i + 8)
            assertThat(window.count { it.startsWith("gtr") }).isAtMost(4)
            assertThat(window.count { it.startsWith("cook") }).isAtMost(1)
        }
    }

    @Test
    fun `a channel the viewer used to open and dropped comes back and is marked`() {
        var s = guitarWithCookingBinge()
        for (d in 60 downTo 52) {
            val at = now - d * day
            s = learn(s, event(PulseKind.CLICK, "OLD", "guitar"), at)
            s = learn(s, event(PulseKind.WATCHED, "OLD", "guitar", 0.95f), at)
        }
        val items = feed() + PulseItem("old1", "OLD", 90_000, 2500, listOf("guitar"), 30)

        val result = PulseRanking.rank(s, items, now)

        assertThat(result.order.indexOf("old1")).isAtMost(5)
        assertThat(result.reasons["old1"]).isEqualTo(PulseReason.REVIVAL)
    }

    @Test
    fun `small channels on a liked topic get early places and a marker`() {
        val items =
            feed() +
                PulseItem("tiny1", "TINY", 4_000, 400, listOf("guitar"), 30) +
                PulseItem("tiny2", "TINY2", 6_000, 500, listOf("guitar"), 31)

        val result = PulseRanking.rank(guitarWithCookingBinge(), items, now)

        assertThat(minOf(result.order.indexOf("tiny1"), result.order.indexOf("tiny2"))).isAtMost(5)
        assertThat(result.reasons.filterKeys { it.startsWith("tiny") }.values).contains(PulseReason.DISCOVERY)
    }

    @Test
    fun `a channel never appears twice in a row while others are available`() {
        val items = feed().map { it.copy(channelId = "SAME" + it.enginePos % 5) }

        val order = PulseRanking.rank(guitarWithCookingBinge(), items, now).order
        val channels = order.map { id -> items.first { it.id == id }.channelId }

        assertThat(channels.zipWithNext().count { (a, b) -> a == b }).isEqualTo(0)
    }

    @Test
    fun `until it has learned enough the engine order stands and nothing is marked`() {
        val result = PulseRanking.rank(PulseState(), feed(), now)

        assertThat(result.order).isEqualTo(feed().map { it.id })
        assertThat(result.reasons).isEmpty()
    }

    @Test
    fun `interest spread over many days outweighs the same interest on one day`() {
        val one = learn(PulseState(), event(PulseKind.LIKED, "X", "t"), now)
        var many = PulseState()
        for (d in 8 downTo 1) many = learn(many, event(PulseKind.LIKED, "X", "t"), now - d * day)

        val oneDay = PulseRanking.topicStrength(one.topics["t"], now)
        val manyDays = PulseRanking.topicStrength(many.topics["t"], now)

        assertThat(manyDays).isGreaterThan(oneDay * 1.5)
    }

    @Test
    fun `dislikes pull an interest down`() {
        var s = PulseState()
        for (d in 8 downTo 1) s = learn(s, event(PulseKind.LIKED, "X", "t"), now - d * day)
        val before = PulseRanking.topicStrength(s.topics["t"], now)

        val disliked = learn(learn(s, event(PulseKind.DISLIKED, "X", "t"), now), event(PulseKind.DISLIKED, "X", "t"), now)

        assertThat(PulseRanking.topicStrength(disliked.topics["t"], now)).isLessThan(before)
    }

    @Test
    fun `a like given early weighs more than a late one`() {
        val early = PulseEvent(PulseKind.LIKED, "a", "a", listOf("t"), durationSec = 600, secondsSinceOpen = 10)
        val late = early.copy(secondsSinceOpen = 400)

        assertThat(PulseLearning.weight(early)).isGreaterThan(PulseLearning.weight(late))
    }
}
