package app.glidetv.home

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.math.abs

/** Only allow the providers' media CDNs, including when reloading a saved selection. */
internal fun externalUrl(provider: Provider, raw: String, cover: Boolean): URL {
    if (provider == Provider.COMMONS) return Commons.mediaUrl(raw)
    val url = URL(raw)
    require(url.protocol == "https" && url.userInfo == null && url.port == -1 && url.ref == null && url.query == null)
    require(url.path.matches(Regex("/[A-Za-z0-9_./-]+")) && ".." !in url.path)
    if (provider == Provider.WALLHAVEN) {
        require(if (cover) url.host == "th.wallhaven.cc" && url.path.startsWith("/lg/")
                else url.host == "w.wallhaven.cc" && url.path.startsWith("/full/"))
    } else {
        require(url.host == "cdn.pixabay.com" && url.path.startsWith("/video/"))
    }
    require(when {
        cover -> url.path.endsWith(".jpg") || url.path.endsWith(".webp")
        provider == Provider.WALLHAVEN -> url.path.endsWith(".jpg") || url.path.endsWith(".png")
        else -> url.path.endsWith(".mp4")
    })
    return url
}

private fun JSONArray.scenes(parse: (JSONObject) -> Scene?): List<Scene> = (0 until length()).mapNotNull {
    runCatching { parse(getJSONObject(it)) }.getOrNull()
}.distinctBy { it.id }

private fun encoded(value: String) = URLEncoder.encode(value, "UTF-8")

internal object Wallhaven {
    private val topics = mapOf("fire" to "campfire", "winter" to "christmas", "space" to "space",
        "night" to "northern lights", "ocean" to "ocean", "alpine" to "mountains", "slides" to "landscape")
    private val lock = Mutex()
    private var lastRequest = 0L
    private val pages = linkedMapOf<Pair<String, Int>, Pair<Long, SceneMatches>>()

    fun dimensions(w: Int, h: Int) = w in 1920..7680 && h in 1080..4320 && abs(9 * w - 16 * h) <= 16
    fun sample(width: Int): Int = when {
        width >= 5760 -> 4
        width >= 2880 -> 2
        else -> 1
    }

    suspend fun search(group: String, page: Int): SceneMatches = lock.withLock {
        val topic = topics.getValue(group)
        val key = group to page
        pages[key]?.let { (time, data) -> if (System.currentTimeMillis() - time in 0 until 900_000L) return@withLock data }
        // Wallhaven: 45 API calls per minute, shared by the gallery and slideshow.
        delay((1400 - (System.nanoTime() / 1_000_000 - lastRequest)).coerceIn(0, 1400))
        currentCoroutineContext().ensureActive()
        lastRequest = System.nanoTime() / 1_000_000
        val url = "https://wallhaven.cc/api/v1/search?q=${encoded(topic)}&purity=100&categories=100" +
            "&atleast=1920x1080&ratios=16x9&page=$page&sorting=favorites"
        val results = parse(group, page, Commons.getJson(URL(url)))
        pages[key] = System.currentTimeMillis() to results
        if (pages.size > 16) pages.remove(pages.keys.first())
        results
    }

    fun parse(group: String, page: Int, response: JSONObject): SceneMatches {
        val meta = response.getJSONObject("meta")
        check(meta.getInt("current_page") == page)
        val results = response.getJSONArray("data").scenes { hit ->
            val id = hit.getString("id")
            val w = hit.getInt("dimension_x")
            val h = hit.getInt("dimension_y")
            if (hit.optString("purity") != "sfw" || hit.optString("category") != "general" || !dimensions(w, h) ||
                hit.optString("file_type") !in listOf("image/jpeg", "image/png") ||
                hit.getLong("file_size") !in 1L..MediaKind.PHOTO.maxBytes.toLong()) return@scenes null
            val thumb = externalUrl(Provider.WALLHAVEN, hit.getJSONObject("thumbs").getString("large"), true)
            val full = externalUrl(Provider.WALLHAVEN, hit.getString("path"), false)
            val source = hit.optString("source").takeIf { it.startsWith("https://") }?.take(250).orEmpty()
            Scene("w_$id", group, MediaKind.PHOTO, false, "$w × $h  ·  $id", full.path.substringAfterLast('/'),
                "", "Wallhaven", source, thumb.toString(), full.toString())
        }
        return SceneMatches(results, if (page < meta.getInt("last_page")) SceneCursor(offset = page) else null)
    }
}

internal object Pixabay {
    class KeyRejected : IOException()
    private const val PAGE = 20
    private const val DAY = 86_400_000L
    private val lock = Mutex()
    private val topics = mapOf("fire" to "fireplace", "winter" to "christmas", "space" to "space",
        "night" to "northern lights", "ocean" to "ocean", "alpine" to "mountains")
    val keyPattern = Regex("[A-Za-z0-9_-]{16,100}")

    suspend fun search(directory: File, group: String, page: Int, key: String): SceneMatches = lock.withLock {
        if (!keyPattern.matches(key)) throw KeyRejected()
        val params = "q=${encoded(topics.getValue(group))}&video_type=all&safesearch=true&min_width=1280" +
            "&min_height=720&per_page=$PAGE&page=$page"
        cached(directory, group, page, key, System.currentTimeMillis()) {
            try {
                Commons.getJson(URL("https://pixabay.com/api/videos/?$params&key=${encoded(key)}"))
            } catch (e: KeyRejected) { throw e }
            catch (e: Commons.Busy) { throw e }
            catch (_: Exception) { throw IOException("Video search unavailable") } // Never propagate a URL with a key.
        }
    }

    // Cache only parsed public fields, never the request URL, raw server response or account details.
    internal fun cached(dir: File, group: String, page: Int, key: String, now: Long, get: () -> JSONObject): SceneMatches {
        dir.mkdirs()
        val name = MessageDigest.getInstance("SHA-256").digest("v1:$group:$page:$key".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val file = File(dir, name)
        if (file.isFile && file.length() in 1..256_000L && now - file.lastModified() in 0 until DAY) {
            runCatching {
                val obj = JSONObject(file.readText())
                val items = obj.getJSONArray("items").scenes { Scene.decode(it.toString(), it.getString("id")) }
                return SceneMatches(items, if (obj.getBoolean("more")) SceneCursor(offset = page) else null)
            }
        }
        val json = get()
        val items = json.getJSONArray("hits").scenes { video(group, it) }
        val more = page * PAGE < json.getInt("totalHits")
        val data = JSONObject().put("more", more).put("items", JSONArray().apply {
            items.forEach { put(JSONObject(checkNotNull(it.encode()))) }
        }).toString()
        check(!data.contains(key))
        dir.listFiles().orEmpty().filter { now - it.lastModified() >= DAY }.forEach { it.delete() }
        val tmp = File(dir, "incoming")
        try {
            tmp.writeText(data)
            check(tmp.renameTo(file))
            file.setLastModified(now)
        } finally { tmp.delete() }
        return SceneMatches(items, if (more) SceneCursor(offset = page) else null)
    }

    private fun video(group: String, hit: JSONObject): Scene? {
        if (hit.optInt("duration") !in 4..120) return null
        val streams = hit.getJSONObject("videos")
        val options = listOf("large", "medium", "small", "tiny").mapNotNull(streams::optJSONObject)
            .filter { it.optInt("width") in 480..1920 && it.optInt("height") in 270..1080 &&
                it.getInt("width") * 4 >= it.getInt("height") * 5 }
        val url = Commons.bestVideo(options.mapNotNull {
            runCatching { Rendition(externalUrl(Provider.PIXABAY, it.getString("url"), false).toString(),
                it.getInt("height"), it.getLong("size")) }.getOrNull()
        })?.url ?: return null
        val cover = options.sortedBy { it.getInt("width") }.firstNotNullOfOrNull {
            runCatching { externalUrl(Provider.PIXABAY, it.getString("thumbnail"), true).toString() }.getOrNull()
        } ?: return null
        val author = hit.getString("user").trim().take(100).ifBlank { return null }
        val title = hit.optString("tags").trim().take(90).ifBlank { author }
        return Scene("p_${hit.getLong("id")}", group, MediaKind.VIDEO, false, title, url.substringAfterLast('/'),
            author, "Pixabay Content License", "https://pixabay.com/service/license-summary/", cover, url)
    }
}
