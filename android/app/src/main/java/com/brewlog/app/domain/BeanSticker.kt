package com.brewlog.app.domain

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * An NFC sticker on a bag of beans. It holds nothing but the link `brewlog://bean/<id>`, so the app keeps no list of
 * stickers: one bag can have several, and a sticker on a jar moves on to the next bag by writing it again.
 */
object BeanSticker {
    private const val PREFIX = "brewlog://bean/"
    /** Longer than any id the apps make up. A sticker can hold anything. */
    private const val MAX_ID = 200

    fun link(beanId: String): String = PREFIX + URLEncoder.encode(beanId, "UTF-8")

    /** The bean a link leads to, null for every other link. */
    fun beanId(link: String?): String? {
        if (link == null || !link.startsWith(PREFIX)) return null
        val id = runCatching { URLDecoder.decode(link.removePrefix(PREFIX), "UTF-8") }.getOrNull() ?: return null
        return id.takeIf { it.isNotBlank() && it.length <= MAX_ID }
    }

    sealed interface Before {
        /** Empty, or its bag is finished or gone: nothing gets lost. */
        data object Free : Before
        data object AlreadyLinked : Before
        /** On another bag that is still open. */
        data class OtherBeans(val bean: Bean) : Before
        /** Something that isn't from BrewCurve, such as a Wi-Fi login. */
        data object SomethingElse : Before
    }

    /** What writing [beanId] would replace. [content]: the link on the sticker, "" for other content, null when it is empty. */
    fun before(content: String?, beanId: String, beans: List<Bean>): Before {
        if (content == null) return Before.Free
        val current = beanId(content) ?: return Before.SomethingElse
        if (current == beanId) return Before.AlreadyLinked
        val other = beans.firstOrNull { it.id == current && !it.isArchived }
        return if (other == null) Before.Free else Before.OtherBeans(other)
    }
}
