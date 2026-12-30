package com.brewlog.app

import com.brewlog.app.domain.Bean
import com.brewlog.app.domain.BeanSticker
import com.brewlog.app.domain.BeanSticker.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BeanStickerTest {
    private val bean412 = Bean(id = "412", name = "Bean 412")
    private val bean413 = Bean(id = "413", name = "Bean 413")

    @Test
    fun aLinkLeadsBackToItsBeans() {
        // Ids from imports can hold anything.
        for (id in listOf("0b8f6f0e-6d1c-4d3e-9a57-3f1f0f9a4c11", "id-1766-ab", "a/b c?d#e%+ü")) {
            assertEquals(id, BeanSticker.beanId(BeanSticker.link(id)))
        }
        assertEquals("brewlog://bean/id-1766-ab", BeanSticker.link("id-1766-ab"))
    }

    @Test
    fun everythingElseLeadsNowhere() {
        for (link in listOf(null, "", "brewlog://beans", "brewlog://bean/", "brewlog://bean/%20", "brewlog://bean/%zz",
            "https://example.com/bean/412", "brewlog://bean/" + "4".repeat(201))) {
            assertNull(link, BeanSticker.beanId(link))
        }
    }

    @Test
    fun asksBeforeReplacingWhatIsStillNeeded() {
        val beans = listOf(bean412, bean413)
        assertEquals(Before.OtherBeans(bean413), BeanSticker.before(BeanSticker.link("413"), "412", beans))
        assertEquals(Before.SomethingElse, BeanSticker.before("https://example.com", "412", beans))
        // Not a link at all, such as a Wi-Fi login.
        assertEquals(Before.SomethingElse, BeanSticker.before("", "412", beans))
    }

    @Test
    fun emptyAndUsedUpStickersAreFree() {
        val finished = listOf(bean412, bean413.copy(isArchived = true))
        assertEquals(Before.Free, BeanSticker.before(null, "412", finished))
        assertEquals(Before.Free, BeanSticker.before(BeanSticker.link("413"), "412", finished))
        assertEquals(Before.Free, BeanSticker.before(BeanSticker.link("deleted"), "412", finished))
        assertEquals(Before.AlreadyLinked, BeanSticker.before(BeanSticker.link("412"), "412", finished))
    }
}
