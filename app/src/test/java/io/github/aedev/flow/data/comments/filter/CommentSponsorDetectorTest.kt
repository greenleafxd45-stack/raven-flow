package io.github.aedev.flow.data.comments.filter

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CommentSponsorDetectorTest {
    @Test
    fun `sponsor notes and codes are promotional`() {
        listOf(
            "This video is sponsored by Acme, use code RAVEN for 20% off",
            "Use code SAVE10 at checkout",
            "Message me on Telegram t.me/somebody for the signal",
            "#ad thanks for the support",
            "Grab it with my affiliate link",
        ).forEach { assertThat(CommentSponsorDetector.isPromotional(it)).isTrue() }
    }

    @Test
    fun `a link next to a sales word is promotional`() {
        assertThat(CommentSponsorDetector.isPromotional("Earn $500 a day with crypto https://example.com/start")).isTrue()
    }

    @Test
    fun `ordinary comments are not`() {
        listOf(
            "Great video, the chorus at 3:12 is perfect",
            "I invested a lot of time learning this and it paid off",
            "Check out the Wikipedia page: https://en.wikipedia.org/wiki/Guitar",
            "",
        ).forEach { assertThat(CommentSponsorDetector.isPromotional(it)).isFalse() }
    }
}
