package app.glidetv

import app.glidetv.home.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import javax.crypto.AEADBadTagException

class MediaSourcesTest {
    @get:Rule val temp = TemporaryFolder()
    private val sample = "example-key-for-test-only"
    private val cdn = "https://cdn.pixabay.com/video/2015/08/08/125-135736646_"
    private fun wall() = JSONObject("""{
        "id":"6l7zv6","purity":"sfw","category":"general","dimension_x":2560,"dimension_y":1440,
        "file_size":358318,"file_type":"image/png","path":"https://w.wallhaven.cc/full/6l/wallhaven-6l7zv6.png",
        "thumbs":{"large":"https://th.wallhaven.cc/lg/6l/6l7zv6.jpg"}
    }""")
    private fun photos(vararg entries: JSONObject) = Wallhaven.parse("space", 2, JSONObject()
        .put("meta", JSONObject().put("current_page", 2).put("last_page", 3)).put("data", JSONArray(entries.toList())))
    private fun stream(label: String, w: Int, h: Int, size: Int) = JSONObject().put("width", w).put("height", h)
        .put("url", "$cdn$label.mp4").put("thumbnail", "$cdn$label.jpg").put("size", size)
    private fun hit() = JSONObject().put("id", 125).put("user", "Coverr-Free-Footage").put("duration", 12)
        .put("tags", "flowers, yellow, blossom").put("videos", JSONObject()
            .put("large", stream("large", 3840, 2160, 6_615_235))
            .put("medium", stream("medium", 1920, 1080, 32_000_000))
            .put("small", stream("small", 1280, 720, 3_562_083))
            .put("tiny", stream("tiny", 480, 270, 426_799)))
    private fun response() = JSONObject().put("totalHits", 42).put("hits", JSONArray().put(hit()))

    @Test fun wallhavenChecksTheActualResultsAndSupportsPng() {
        val result = photos(wall().put("purity", "sketchy"), wall().put("file_size", 8_000_000),
            wall().put("dimension_y", 1800), wall().put("path", "https://other.example/photo.jpg"))
        assertTrue(result.scenes.isEmpty())
        val accepted = photos(wall(), wall())
        assertEquals(SceneCursor(offset = 2), accepted.next)
        val scene = accepted.scenes.single()
        assertEquals("w_6l7zv6", scene.id)
        assertEquals("https://wallhaven.cc/w/6l7zv6", scene.source)
        assertEquals(scene, Scene.decode(scene.encode(), scene.id))
    }

    @Test fun photosHaveBoundedDecodingAndTvDimensions() {
        assertFalse(Wallhaven.dimensions(1280, 720))
        assertFalse(Wallhaven.dimensions(15360, 8640))
        for (width in 1920..7680 step 16) {
            assertTrue(Wallhaven.dimensions(width, width * 9 / 16))
            assertTrue(width / Wallhaven.sample(width) <= 2880)
        }
    }

    @Test fun noCollisionsOrPathComponentsAndOldSelectionsStillDecode() {
        val old = Scene("125", "space", MediaKind.VIDEO, false, "a", "a", "b", "CC0", "", "thumb")
        val json = JSONObject(old.encode()!!).put("id", 125).apply { remove("media") }.toString()
        assertEquals(old, Scene.decode(json, "125"))
        assertNull(Scene.decode(json, "p_125"))
        assertNotEquals(old.id, old.copy(id = "p_125").id)
        listOf("w_../abc", "0", "../125", "p_125/", "w_6l7zv6").forEach { id ->
            assertThrows(IllegalArgumentException::class.java) { old.copy(id = id) }
        }
    }

    @Test fun pixabayPicksTvStreamAndSmallestPosterWithCredit() {
        val results = Pixabay.cached(temp.root, "space", 1, sample, 1000, ::response)
        val scene = results.scenes.single()
        assertEquals("p_125", scene.id)
        assertEquals("${cdn}small.mp4", scene.media)
        assertEquals("${cdn}tiny.jpg", scene.thumbnail)
        assertEquals("Coverr-Free-Footage", scene.artist)
        assertEquals("https://pixabay.com/videos/id-125/", scene.source)
        assertEquals(SceneCursor(offset = 1), results.next)
        assertEquals(scene, Scene.decode(scene.encode(), scene.id))
    }

    @Test fun skipsLongOrInvalidPixabayResultsAndStopsAtLastPage() {
        val malformed = hit().apply { getJSONObject("videos").getJSONObject("small").put("url", "https://other.example/video.mp4") }
        val page = Pixabay.cached(temp.root, "space", 3, sample, 1000) {
            response().put("hits", JSONArray().put(malformed).put(hit().put("duration", 121)).put(hit().put("user", "")))
        }
        assertTrue(page.scenes.isEmpty())
        assertNull(page.next)
    }

    @Test fun pixabayResponsesAreCachedForOneDayWithoutSecrets() {
        var calls = 0
        fun page(time: Long, key: String = sample) = Pixabay.cached(temp.root, "space", 1, key, time) {
            calls++; response().put("account", key)
        }
        val start = 1_800_000_000_000L
        assertEquals(page(start), page(start + 86_399_999))
        assertEquals(1, calls)
        val cache = temp.root.listFiles()!!.single()
        assertFalse(sample in cache.name || sample in cache.readText())
        page(start + 86_400_000)
        page(start + 86_400_000, "second-fixture-key-for-test")
        assertEquals(3, calls)
    }

    @Test fun sjclPhoneSubmissionOpensOnTvAndRequiresAuthentication() {
        val packet = "000000110000001700000013e708e6ec90d0dbe26d5e9cf951ba9c41ed47752de85c0952410297cc4cb67b336e17a485e4b411008b"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val secret = ByteArray(32) { 1 }
        assertEquals(sample, PixabayTransfer.decrypt(secret, packet))
        packet[4]++
        assertThrows(AEADBadTagException::class.java) { PixabayTransfer.decrypt(secret, packet) }
    }

    @Test fun mixedFeedSurvivesOneUnavailableProvider() = runBlocking {
        val feed = SceneSearch.Feed()
        feed.load("space", null) { _, kind, _ ->
            if (kind == MediaKind.VIDEO) throw Pixabay.KeyRejected()
            SceneMatches(photos(wall()).scenes, null)
        }
        assertEquals("w_6l7zv6", feed.pages.single().single().id)
        assertTrue(feed.partialError is Pixabay.KeyRejected)
        assertTrue(feed.canLoadMore)
    }
}
