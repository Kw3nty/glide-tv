package app.glidetv.home

import android.content.Context
import android.text.Html
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.io.File
import kotlin.random.Random

internal data class SceneCursor(val term: Int = 0, val offset: Int = 0)
internal data class SceneMatches(val scenes: List<Scene>, val next: SceneCursor?)

/** Search File: by theme, then use Commons metadata to keep TV-friendly, attributed media. */
internal object SceneSearch {
    private val topics = mapOf(
        "fire" to listOf("campfire", "fireplace", "bonfire"),
        "winter" to listOf("fireworks", "christmas_tree", "snowfall"),
        "space" to listOf("nebula", "galaxy", "star_cluster"),
        "night" to listOf("aurora_borealis", "milky_way", "northern_lights"),
        "ocean" to listOf("ocean_waves", "seascape", "tropical_beach"),
        "alpine" to listOf("waterfall", "mountain_lake", "alpine"),
    )
    private const val PAGE = 20
    private const val MAX_OFFSET = 200
    private val offTopic = mapOf(
        "fire" to Regex("impacts|fireplace (?:ruin|fender)|museum|coat of arms|safety|marble fireplace|gamma-ray", RegexOption.IGNORE_CASE),
        "winter" to Regex("cosmic|solar|celestial|stellar|galax|nebula|NASA|CIRA|figures watching", RegexOption.IGNORE_CASE),
        "ocean" to Regex("CIRA|geograph\\.org|portrait|painting", RegexOption.IGNORE_CASE),
    )
    private val ccName = Regex("^CC BY(?:-SA)? [1-4]\\.[05](?: [a-zA-Z]+)?$")
    private val ccUrl = Regex("^https://creativecommons\\.org/(?:licenses/(?:by|by-sa)/[1-4]\\.[05]|publicdomain/zero/1\\.0)(?:/[a-zA-Z.]+)*/?$")
    private val excluded = Regex("\\b(?:explosion|disaster|storm damage|wildfire|tutorial|documentary|flag|map|logo|diagram|performance|nudity|nude|pornography|erotica|graffiti)\\b", RegexOption.IGNORE_CASE)
    private val explicitContent = Regex("\\b(?:nudity|nude|pornography|erotica|genitals|sex acts|graphic violence)\\b", RegexOption.IGNORE_CASE)

    @Suppress("DEPRECATION")
    private fun plain(html: String, maxLength: Int) = Html.fromHtml(html.take(4_096)).toString()
        .replace(Regex("[\\p{C}\\s]+"), " ").trim().take(maxLength)

    internal fun suitable(kind: MediaKind, width: Int, height: Int, bytes: Long, seconds: Double): Boolean {
        if (height <= 0 || width * 4L < height * 5L) return false
        return when (kind) {
            MediaKind.PHOTO -> width >= 1200
            MediaKind.GIF -> width in 360..1920 && height <= 1080 && bytes in 1..kind.maxBytes.toLong()
            MediaKind.VIDEO -> width >= 720 && seconds in 4.0..120.0
        }
    }

    internal fun nextCursor(current: SceneCursor, offset: Int, termCount: Int): SceneCursor? = when {
        offset in (current.offset + 1)..MAX_OFFSET -> current.copy(offset = offset)
        current.term + 1 < termCount -> SceneCursor(current.term + 1)
        else -> null
    }

    private fun candidate(group: String, page: JSONObject): Scene? {
        val id = page.optInt("pageid")
        val original = page.optString("title").removePrefix("File:").take(240)
        if (id <= 0 || original.isBlank() || excluded.containsMatchIn(original.replace('_', ' ')) ||
            offTopic[group]?.containsMatchIn(original) == true) return null
        val info = page.optJSONArray("videoinfo")?.optJSONObject(0) ?: return null
        val kind = when (info.optString("mime")) {
            "image/jpeg" -> MediaKind.PHOTO
            "image/gif" -> MediaKind.GIF
            "video/webm", "application/ogg", "video/ogg" -> MediaKind.VIDEO
            else -> return null
        }
        if (!suitable(kind, info.optInt("width"), info.optInt("height"), info.optLong("size"), info.optDouble("duration"))) return null
        if (kind == MediaKind.VIDEO && Commons.videoUrl(info) == null) return null
        val width = info.optInt("thumbwidth")
        val height = info.optInt("thumbheight")
        if (width !in 1..640 || height !in 1..640) return null
        val thumb = Commons.mediaUrl(info.getString("thumburl")).toString()
        val metadata = info.optJSONObject("extmetadata") ?: return null
        fun value(key: String) = metadata.optJSONObject(key)?.optString("value").orEmpty()
        val license = plain(value("LicenseShortName"), 45)
        val terms = value("LicenseUrl").trim().let { if (it.startsWith("//")) "https:$it" else it.replaceFirst("http://", "https://") }
        if (value("Restrictions").isNotBlank() || explicitContent.containsMatchIn(value("Categories")) ||
            !(license == "Public domain" && terms.isEmpty() ||
                (license == "CC0" || ccName.matches(license)) && ccUrl.matches(terms))) return null
        val artist = plain(value("Attribution").ifBlank { value("Artist") }, 1024)
        if (artist.isBlank() && license != "Public domain") return null
        val title = plain(original.substringBeforeLast('.').replace('_', ' '), 100)
        if (title.isBlank()) return null
        return Scene(id.toString(), group, kind, false, title, original, artist, license, terms, thumb)
    }

    suspend fun fetch(context: Context, group: String, kind: MediaKind, cursor: SceneCursor, pixabay: Boolean): SceneMatches = withContext(Dispatchers.IO) {
        if (kind == MediaKind.PHOTO) return@withContext Wallhaven.search(group, cursor.offset + 1)
        if (kind == MediaKind.VIDEO && pixabay) return@withContext Pixabay.search(File(context.cacheDir, "pixabay-api"),
            group, cursor.offset + 1, PixabayKey.read(context) ?: throw Pixabay.KeyRejected())
        val terms = topics.getValue(group)
        val type = when (kind) {
            MediaKind.PHOTO -> error("Photos use Wallhaven")
            MediaKind.GIF -> " filemime:image/gif"
            MediaKind.VIDEO -> " filetype:video"
        }
        val search = URLEncoder.encode("intitle:${terms[cursor.term]}$type", "UTF-8")
        val offset = if (cursor.offset > 0) "&gsroffset=${cursor.offset}&continue=gsroffset%7C%7C" else ""
        // Commons возвращает GIF со всеми кадрами даже для миниатюр.
        val width = if (kind == MediaKind.GIF) 120 else 330
        val response = Commons.query("&generator=search&gsrnamespace=6&gsrsearch=$search&gsrlimit=$PAGE" +
            "&viurlwidth=$width&viprop=url%7Csize%7Cmime%7Cderivatives%7Cextmetadata" +
            "&viextmetadatafilter=Artist%7CAttribution%7CLicenseShortName%7CLicenseUrl%7CRestrictions%7CCategories$offset", 768 * 1024)
        currentCoroutineContext().ensureActive()
        val pages = response.optJSONObject("query")?.optJSONArray("pages") ?: JSONArray()
        val results = (0 until pages.length()).mapNotNull(pages::optJSONObject).sortedBy { it.optInt("index") }
            .mapNotNull { runCatching { candidate(group, it) }.getOrNull() }
            .filter { it.kind == kind }.distinctBy { it.id }
        SceneMatches(results, nextCursor(cursor, response.optJSONObject("continue")?.optInt("gsroffset") ?: 0, terms.size))
    }

    class Feed(private val random: Random = Random.Default) {
        val pages = mutableListOf<List<Scene>>()
        var index = 0
        private class Queue {
            var next: SceneCursor? = SceneCursor()
            val pending = mutableListOf<Scene>()
            val seen = mutableSetOf<String>()
        }
        private val queues = mutableMapOf<MediaKind, Queue>()
        val canLoadMore get() = queues.isEmpty() || queues.values.any { it.pending.isNotEmpty() || it.next != null }
        var partialError: Exception? = null
            private set

        suspend fun load(group: String, kind: MediaKind?,
                         query: suspend (String, MediaKind, SceneCursor) -> SceneMatches) {
            val kinds = kind?.let(::listOf) ?: listOf(MediaKind.PHOTO, MediaKind.VIDEO)
            val sources = kinds.associateWith { queues.getOrPut(it) { Queue() } }
            suspend fun fill(format: MediaKind, queue: Queue): Exception? {
                try {
                    repeat(3) {
                        val at = queue.next ?: return null
                        if (queue.pending.size >= 6 / kinds.size) return null
                        val found = query(group, format, at)
                        currentCoroutineContext().ensureActive()
                        queue.next = found.next
                        queue.pending += found.scenes.filter { it.kind == format && queue.seen.add(it.id) }.shuffled(random)
                    }
                    return null
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { return e }
            }
            partialError = coroutineScope {
                sources.map { (format, queue) -> async { fill(format, queue) } }.mapNotNull { it.await() }.firstOrNull()
            }
            val entries = mutableListOf<Scene>()
            while (entries.size < 6 && sources.values.any { it.pending.isNotEmpty() }) {
                for (queue in sources.values) if (entries.size < 6 && queue.pending.isNotEmpty()) entries += queue.pending.removeAt(0)
            }
            if (entries.isEmpty()) {
                partialError?.let { throw it }
                return
            }
            pages.add(entries)
            index = pages.lastIndex
        }
    }
}
