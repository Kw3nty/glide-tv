package app.glidetv

import app.glidetv.home.MediaKind
import app.glidetv.home.Scene
import app.glidetv.home.SceneCursor
import app.glidetv.home.SceneMatches
import app.glidetv.home.SceneSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class SceneSearchTest {
    private fun sample(id: Int, kind: MediaKind = MediaKind.PHOTO) =
        Scene(id.toString(), "space", kind, false, "Sample $id", "Sample $id", "Author", "CC BY 4.0", "")

    @Test fun tvMediaStaysWithinFormatLimits() {
        assertTrue(SceneSearch.suitable(MediaKind.PHOTO, 1920, 1080, 0, 0.0))
        assertFalse(SceneSearch.suitable(MediaKind.PHOTO, 1080, 1920, 0, 0.0))
        assertFalse(SceneSearch.suitable(MediaKind.VIDEO, 1920, 1080, 0, Double.NaN))
        assertFalse(SceneSearch.suitable(MediaKind.VIDEO, 1920, 1080, 0, 121.0))
        assertTrue(SceneSearch.suitable(MediaKind.VIDEO, 1920, 1080, 0, 30.0))
        val gifLimit = MediaKind.GIF.maxBytes.toLong()
        assertTrue(SceneSearch.suitable(MediaKind.GIF, 1280, 720, gifLimit, 0.0))
        assertFalse(SceneSearch.suitable(MediaKind.GIF, 1280, 720, gifLimit + 1, 0.0))
    }

    @Test fun continuationAdvancesThroughQueriesAndCannotLoop() {
        assertEquals(SceneCursor(0, 20), SceneSearch.nextCursor(SceneCursor(), 20, 3))
        assertEquals(SceneCursor(1), SceneSearch.nextCursor(SceneCursor(0, 20), 20, 3))
        assertEquals(SceneCursor(2), SceneSearch.nextCursor(SceneCursor(1, 200), 220, 3))
        assertNull(SceneSearch.nextCursor(SceneCursor(2, 20), 0, 3))
    }

    @Test fun nextPageKeepsUniqueFilesAndTheChosenFilter() = runBlocking {
        val feed = SceneSearch.Feed(Random(7))
        val cursors = mutableListOf<SceneCursor>()
        val loader: suspend (String, MediaKind?, SceneCursor) -> SceneMatches = { group, kind, cursor ->
            assertEquals("space", group)
            assertEquals(MediaKind.PHOTO, kind)
            cursors += cursor
            if (cursor.offset == 0) SceneMatches((1..9).map(::sample), SceneCursor(0, 20))
            else SceneMatches((5..12).map(::sample), null)
        }
        feed.load("space", MediaKind.PHOTO, loader)
        assertEquals(listOf(SceneCursor()), cursors)
        assertEquals(6, feed.pages.single().size)
        feed.load("space", MediaKind.PHOTO, loader)
        assertEquals(listOf(SceneCursor(), SceneCursor(0, 20)), cursors)
        assertEquals((1..12).toSet(), feed.pages.flatten().map { it.id.toInt() }.toSet())
        assertEquals(12, feed.pages.flatten().size)
        assertFalse(feed.canLoadMore)
    }

    @Test fun mixedPageAddsAVideoWhenAvailable() = runBlocking {
        val feed = SceneSearch.Feed(Random(42))
        feed.load("space", null) { _, kind, _ ->
            if (kind == MediaKind.PHOTO) SceneMatches((1..8).map(::sample), null)
            else SceneMatches(listOf(sample(30, MediaKind.VIDEO)), null)
        }
        assertEquals(setOf(MediaKind.VIDEO, MediaKind.PHOTO), feed.pages.single().map { it.kind }.toSet())
    }

    @Test fun failureLeavesExistingPageAndMoreCanRetry() = runBlocking {
        val feed = SceneSearch.Feed(Random(4))
        feed.load("space", MediaKind.PHOTO) { _, _, _ -> SceneMatches((1..6).map(::sample), SceneCursor(0, 20)) }
        val original = feed.pages.single()
        val error = IllegalStateException("Offline")
        val thrown = runCatching { feed.load("space", MediaKind.PHOTO) { _, _, _ -> throw error } }.exceptionOrNull()
        assertSame(error, thrown)
        assertEquals(original, feed.pages.single())
        assertTrue(feed.canLoadMore)
        feed.load("space", MediaKind.PHOTO) { _, _, cursor ->
            assertEquals(SceneCursor(0, 20), cursor)
            SceneMatches(listOf(sample(10)), null)
        }
        assertEquals(listOf("10"), feed.pages.last().map { it.id })
    }

    @Test fun cancellationDoesNotCreateAPageOrSkipTheQuery() = runBlocking {
        val feed = SceneSearch.Feed()
        val thrown = runCatching {
            feed.load("space", MediaKind.VIDEO) { _, _, _ -> throw CancellationException("Tab changed") }
        }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
        assertTrue(feed.pages.isEmpty())
        feed.load("space", MediaKind.VIDEO) { _, _, cursor ->
            assertEquals(SceneCursor(), cursor)
            SceneMatches(listOf(sample(10, MediaKind.VIDEO)), null)
        }
        assertEquals(1, feed.pages.size)
    }
}
