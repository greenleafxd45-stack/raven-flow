package io.github.aedev.flow.data.comments.filter

/**
 * Spots comments that are selling or promoting something: sponsor notes, promo and discount codes,
 * affiliate links, and the "message me on Telegram" kind of spam. It reads only the comment's own text.
 */
object CommentSponsorDetector {
    private val strong =
        listOf(
            "sponsored by",
            "sponsored video",
            "this video is sponsored",
            "paid promotion",
            "paid partnership",
            "#ad",
            "#sponsored",
            "#promo",
            "promo code",
            "promocode",
            "use code",
            "discount code",
            "coupon code",
            "affiliate",
            "referral link",
            "referral code",
            "link in bio",
            "link in my bio",
            "link in description",
            "t.me/",
            "wa.me/",
            "telegram me",
            "whatsapp me",
            "dm me",
            "text me on",
            "message me on",
            "contact me on",
        )

    private val weak =
        listOf(
            "crypto",
            "bitcoin",
            "forex",
            "investment",
            "invest ",
            "earn $",
            "earning",
            "giveaway",
            "free gift",
            "click here",
            "check out my",
            "subscribe to my",
            "my channel",
            "limited offer",
            "% off",
            "sign up",
            "join now",
        )

    private val link = Regex("""(https?://|www\.|\b[a-z0-9-]+\.(com|net|org|io|co|me|ly|gg|xyz)/)""", RegexOption.IGNORE_CASE)

    fun isPromotional(text: String): Boolean {
        if (text.isBlank()) return false
        val t = text.lowercase()
        if (strong.any { it in t }) return true
        return link.containsMatchIn(t) && weak.any { it in t }
    }
}
