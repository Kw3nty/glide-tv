package app.glidetv

import app.glidetv.home.RecentSlot
import app.glidetv.home.RecentViewing
import app.glidetv.home.WatchItem
import app.glidetv.home.WatchNext
import org.junit.Assert.*
import org.junit.Test

class RecentViewingTest {
    private val apps = linkedMapOf("ru.yourok.torrserve" to "TorrServe Matrix", "tv.animeon.personal" to "AnimeOn TV",
        "cc.animeon.tv" to "AnimeOn TV", "org.smarttube.beta" to "SmartTube beta")
    private fun episode(pkg: String, at: Long) = WatchItem(at, pkg, "Test $at", "", null, null,
        WatchNext.TYPE_CONTINUE, at, 100, 1000)

    @Test fun `slot order is fixed even with duplicate AnimeOn labels`() {
        val chosen = RecentSlot.values().map { it.choose(apps, null, listOf(episode("tv.animeon.personal", 42))) }
        assertEquals(listOf("org.smarttube.beta", "cc.animeon.tv", "ru.yourok.torrserve"), chosen)
        assertNull(RecentSlot.ANIMEON.choose(apps - "cc.animeon.tv", null, emptyList()))
    }

    @Test fun `an explicit choice cannot bring back a hidden app`() {
        assertEquals("tv.animeon.personal", RecentSlot.ANIMEON.choose(apps, "tv.animeon.personal", emptyList()))
        assertNull(RecentSlot.ANIMEON.choose(apps - "tv.animeon.personal", "tv.animeon.personal", emptyList()))
    }

    @Test fun `busy apps cannot crowd other apps out of the three slots`() {
        val rows = (1L..20L).map { episode("org.smarttube.beta", it + 100) } +
            listOf(episode("cc.animeon.tv", 50), episode("ru.yourok.torrserve", 24))
        val picked = WatchNext.pick(rows, 200, apps.keys, "app.glidetv", onePerApp = true)
        assertEquals(listOf(120L, 50L, 24L), picked.map { it.id })
    }

    @Test fun `only history channels are eligible for playback`() {
        assertTrue(RecentViewing.historyChannel(RecentSlot.ANIMEON, "AnimeOn TV", "continue2", null))
        assertFalse(RecentViewing.historyChannel(RecentSlot.ANIMEON, "AnimeOn TV", "popular", null))
        assertTrue(RecentViewing.historyChannel(RecentSlot.SMARTTUBE, "Verlauf", "2", null))
        assertTrue(RecentViewing.historyChannel(RecentSlot.SMARTTUBE, "", null, "https://www.youtube.com/tv#/zylon-surface?c=FEmy_youtube&resume"))
        assertFalse(RecentViewing.historyChannel(RecentSlot.SMARTTUBE, "Рекомендации", "3", null))
        assertFalse(RecentViewing.historyChannel(RecentSlot.TORRSERVE, "TorrServe", null, null))
    }
}
