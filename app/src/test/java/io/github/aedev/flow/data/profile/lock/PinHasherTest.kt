package io.github.aedev.flow.data.profile.lock

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PinHasherTest {
    @Test
    fun `the right PIN matches and a wrong one does not`() {
        val stored = PinHasher.hash("4821")

        assertThat(PinHasher.matches("4821", stored.salt, stored.hash, stored.iterations)).isTrue()
        assertThat(PinHasher.matches("4822", stored.salt, stored.hash, stored.iterations)).isFalse()
    }

    @Test
    fun `the same PIN hashes differently each time`() {
        val a = PinHasher.hash("4821")
        val b = PinHasher.hash("4821")

        assertThat(a.salt).isNotEqualTo(b.salt)
        assertThat(a.hash).isNotEqualTo(b.hash)
    }

    @Test
    fun `a damaged record never matches`() {
        assertThat(PinHasher.matches("4821", "not base64!!", "also not", 1000)).isFalse()
    }
}
