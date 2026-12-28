package app.glidetv

import app.glidetv.home.Commons
import app.glidetv.home.MediaKind
import app.glidetv.home.Rendition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CommonsTest {
    @Test fun selectsLargestTvRenditionWithinBudget() {
        val versions = listOf(480, 2160, 1080, 720).map { Rendition("$it.webm", it, 4_000_000) }
        assertEquals(1080, Commons.bestVideo(versions)?.height)
        assertEquals(720, Commons.bestVideo(versions.map {
            if (it.height == 1080) it.copy(bytes = MediaKind.VIDEO.maxBytes + 1L) else it
        })?.height)
    }

    @Test fun skipsUnknownAndOversizedSources() {
        assertNull(Commons.bestVideo(listOf(Rendition("a", 360, 1024), Rendition("b", 720, 0),
            Rendition("c", 1080, 80_000_000), Rendition("d", 2160, 12_000_000))))
    }

    @Test fun resolvesCommonsThumbnailsWithoutChangingEncodedNames() {
        val path = "/wikipedia/commons/thumb/1/1a/Blue%20Sky.jpg/1920px-Blue%20Sky.jpg?x=1"
        assertEquals("https://upload.wikimedia.org$path", Commons.mediaUrl("https://thumb.wikimedia.org$path").toString())
    }

    @Test fun refusesUnrelatedMediaAddresses() {
        listOf("http://upload.wikimedia.org/wikipedia/commons/a.jpg", "https://other.example/wikipedia/commons/x",
            "https://upload.wikimedia.org:8000/wikipedia/commons/y", "https://upload.wikimedia.org/unrelated").forEach {
            assertThrows(IllegalArgumentException::class.java) { Commons.mediaUrl(it) }
        }
    }
}
