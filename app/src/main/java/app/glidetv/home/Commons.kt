package app.glidetv.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.glidetv.BuildConfig
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal enum class MediaKind(val maxBytes: Int) {
    PHOTO(6 * 1024 * 1024), GIF(12 * 1024 * 1024), VIDEO(24 * 1024 * 1024),
}

internal enum class Provider(val label: String) {
    COMMONS("Wikimedia Commons"), WALLHAVEN("Wallhaven"), PIXABAY("Pixabay")
}

/** Числовые id Commons остаются именами старых файлов; другим источникам выделены префиксы. */
internal data class Scene(
    val id: String, val group: String, val kind: MediaKind, val snow: Boolean,
    val title: String, val original: String, val artist: String, val license: String, val terms: String,
    val thumbnail: String = "", val media: String = "",
) {
    val provider = when {
        commonsId.matches(id) -> Provider.COMMONS
        wallId.matches(id) && kind == MediaKind.PHOTO -> Provider.WALLHAVEN
        videoId.matches(id) && kind == MediaKind.VIDEO -> Provider.PIXABAY
        else -> throw IllegalArgumentException("Invalid media ID")
    }
    val source get() = when (provider) {
        Provider.COMMONS -> "https://commons.wikimedia.org/?curid=$id"
        Provider.WALLHAVEN -> "https://wallhaven.cc/w/${id.drop(2)}"
        Provider.PIXABAY -> "https://pixabay.com/videos/id-${id.drop(2)}/"
    }

    fun encode(): String? = if (thumbnail.isEmpty()) null else JSONObject().apply {
        put("id", id); put("group", group); put("kind", kind.name); put("snow", snow)
        put("title", title); put("original", original); put("artist", artist)
        put("license", license); put("terms", terms); put("thumbnail", thumbnail); put("media", media)
    }.toString()

    companion object {
        private val commonsId = Regex("[1-9][0-9]{0,9}")
        private val wallId = Regex("w_[a-z0-9]{6}")
        private val videoId = Regex("p_[1-9][0-9]{0,11}")
        private fun from(obj: JSONObject, title: String) = Scene(obj.get("id").toString(), obj.getString("group"),
            MediaKind.valueOf(obj.getString("kind")), obj.optBoolean("snow"), obj.getString(title),
            obj.getString("original"), obj.getString("artist"), obj.getString("license"), obj.getString("terms"),
            obj.optString("thumbnail"), obj.optString("media"))

        fun decode(raw: String?, id: String?): Scene? = raw?.let {
            runCatching { from(JSONObject(it), "title") }.getOrNull()?.takeIf { scene -> scene.id == id }
        }

        @Suppress("DEPRECATION")
        fun catalog(context: Context): List<Scene> {
            val lang = if (context.resources.configuration.locale.language == "ru") "ru" else "en"
            val list = context.assets.open("scenes/index.json").bufferedReader().use { JSONArray(it.readText()) }
            return List(list.length()) { index -> from(list.getJSONObject(index), lang) }
        }
    }
}

internal data class Rendition(val url: String, val height: Int, val bytes: Long)

internal object Commons {
    private const val API = "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2" +
        "&prop=videoinfo"
    private const val CACHE_LIMIT = 72L * 1024 * 1024
    private val lock = Mutex()
    private val covers = Mutex()
    private val apiLock = Mutex()
    private val retryAfter = java.util.concurrent.ConcurrentHashMap<String, Long>()
    class Busy : Exception()

    internal fun mediaUrl(raw: String): URL {
        val url = URL(raw)
        require(url.protocol == "https" && url.userInfo == null && url.port == -1 &&
            url.host in setOf("upload.wikimedia.org", "thumb.wikimedia.org") && url.path.startsWith("/wikipedia/commons/"))
        // Один CDN для миниатюр и оригиналов, в том числе на ТВ без доступа к thumb.wikimedia.org.
        return URL("https", "upload.wikimedia.org", url.file)
    }

    internal fun bestVideo(options: List<Rendition>) = options.filter {
        it.height in 480..1080 && it.bytes in 1L..MediaKind.VIDEO.maxBytes.toLong()
    }.maxByOrNull { it.height }

    private fun <T> request(url: URL, limit: Int, block: (HttpsURLConnection) -> T): T {
        if (System.currentTimeMillis() < (retryAfter[url.host] ?: 0L)) throw Busy()
        val conn = url.openConnection() as HttpsURLConnection
        try {
            conn.setRequestProperty("User-Agent", "GlideTV/${BuildConfig.VERSION_NAME} (https://github.com/Kw3nty/glide-tv)")
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            if (conn.responseCode == 429) {
                retryAfter[url.host] = System.currentTimeMillis() + conn.getHeaderFieldInt("Retry-After", 60).coerceIn(1, 3600) * 1000L
                throw Busy()
            }
            if (url.host == "pixabay.com" && conn.responseCode in listOf(400, 401, 403)) throw Pixabay.KeyRejected()
            check(conn.responseCode == 200 && conn.contentLength <= limit)
            return block(conn)
        } finally { conn.disconnect() }
    }

    internal fun getJson(url: URL, limit: Int = 512 * 1024) = request(url, limit) { conn ->
        JSONObject(String(conn.inputStream.use { readBounded(it, limit) }, Charsets.UTF_8))
    }

    suspend fun query(params: String, limit: Int): JSONObject = apiLock.withLock {
        val response = getJson(URL(API + params), limit)
        if (response.has("error")) throw Busy()
        response
    }

    fun videoUrl(info: JSONObject): String? {
        val sources = info.optJSONArray("derivatives") ?: JSONArray()
        val duration = info.optDouble("duration", 0.0)
        val options = buildList {
            for (i in 0 until sources.length()) {
                val entry = sources.getJSONObject(i)
                if (entry.optString("type").startsWith("video/webm")) {
                    add(Rendition(entry.getString("src"), entry.optInt("height"),
                        (entry.optLong("bandwidth") * duration / 8).toLong()))
                }
            }
            if (info.getString("mime") == "video/webm") {
                add(Rendition(info.getString("url"), info.getInt("height"), info.getLong("size")))
            }
        }
        return bestVideo(options)?.url
    }

    private suspend fun resolve(scene: Scene): URL {
        if (scene.provider != Provider.COMMONS) return externalUrl(scene.provider, scene.media, false)
        val page = query("&viprop=url%7Csize%7Cmime%7Cderivatives&viurlwidth=1920&pageids=${scene.id}", 128 * 1024)
            .getJSONObject("query").getJSONArray("pages").getJSONObject(0)
        check(page.getInt("pageid").toString() == scene.id)
        val info = page.getJSONArray("videoinfo").getJSONObject(0)
        val mime = info.getString("mime")
        val address = when (scene.kind) {
            MediaKind.PHOTO -> {
                check(mime == "image/jpeg")
                if (info.getInt("width") <= 1920) info.getString("url") else info.getString("thumburl")
            }
            MediaKind.GIF -> {
                check(mime == "image/gif" && info.getLong("size") <= scene.kind.maxBytes)
                info.getString("url")
            }
            MediaKind.VIDEO -> {
                check(mime == "video/webm" || mime == "application/ogg" || mime == "video/ogg")
                checkNotNull(videoUrl(info))
            }
        }
        return mediaUrl(address)
    }

    /** Отдельный кеш: пролистывание поиска не вытесняет установленные фон и заставку. */
    suspend fun cover(ctx: Context, scene: Scene): Bitmap = covers.withLock {
        if (scene.thumbnail.isEmpty()) return@withLock ctx.assets.open("scenes/${scene.id}.webp").use {
            checkNotNull(BitmapFactory.decodeStream(it))
        }
        val dir = File(ctx.cacheDir, "scene-covers").apply { mkdirs() }
        val file = File(dir, scene.id)
        val limit = if (scene.kind == MediaKind.GIF) 768 * 1024 else 384 * 1024
        val cached = file.isFile && file.length() in 1L..limit.toLong()
        val thumb = if (scene.kind == MediaKind.GIF) scene.thumbnail.replace("/330px-", "/120px-") else scene.thumbnail
        val bytes = if (cached) file.readBytes() else request(externalUrl(scene.provider, thumb, true), limit) { conn ->
            conn.inputStream.use { readBounded(it, limit) }
        }
        currentCoroutineContext().ensureActive()
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val max = if (scene.provider == Provider.COMMONS) 640 else 1920
        if (opts.outWidth !in 1..max || opts.outHeight !in 1..max) { file.delete(); error("Invalid cover") }
        opts.inJustDecodeBounds = false
        opts.inSampleSize = 1
        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 640) opts.inSampleSize *= 2
        val cover = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: run { file.delete(); error("Invalid cover") }
        runCatching {
            if (!cached) {
                file.writeBytes(bytes)
                var bytesUsed = 0L
                dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.forEachIndexed { i, item ->
                    bytesUsed += item.length()
                    if (i >= 48 || bytesUsed > 5L * 1024 * 1024) item.delete()
                }
            } else file.setLastModified(System.currentTimeMillis())
        }
        cover
    }

    internal fun checkImage(opts: BitmapFactory.Options, kind: MediaKind) {
        check(opts.outWidth in 1..2048 && opts.outHeight in 1..1600 && opts.outWidth * opts.outHeight <= 3_200_000)
        check(opts.outMimeType == if (kind == MediaKind.GIF) "image/gif" else "image/jpeg")
    }

    private fun normalizePhoto(temp: File, bounds: BitmapFactory.Options) {
        check(bounds.outMimeType in listOf("image/png", "image/jpeg"))
        check(Wallhaven.dimensions(bounds.outWidth, bounds.outHeight))
        if (bounds.outWidth == 1920 && bounds.outMimeType == "image/jpeg") return
        bounds.inJustDecodeBounds = false
        bounds.inSampleSize = Wallhaven.sample(bounds.outWidth)
        val decoded = checkNotNull(BitmapFactory.decodeFile(temp.path, bounds))
        val photo = if (decoded.width > 1920) Bitmap.createScaledBitmap(decoded, 1920, 1080, true) else decoded
        if (decoded !== photo) decoded.recycle()
        try { temp.outputStream().use { check(photo.compress(Bitmap.CompressFormat.JPEG, 91, it)) } }
        finally { photo.recycle() }
    }

    /** Вызывается на IO. Незавершённые файлы не попадут в проигрыватель даже при выходе во время загрузки. */
    suspend fun file(ctx: Context, scene: Scene, progress: (Int) -> Unit): File = lock.withLock {
        val dir = File(ctx.cacheDir, "scenes").apply { mkdirs() }
        val file = File(dir, scene.id)
        val limit = scene.kind.maxBytes
        if (file.isFile && file.length() in 1L..limit.toLong()) {
            file.setLastModified(System.currentTimeMillis())
            return@withLock file
        }
        val temp = File(dir, "incoming")
        val job = currentCoroutineContext()
        try {
            val url = resolve(scene)
            job.ensureActive()
            request(url, limit) { conn ->
                val size = conn.contentLength
                var total = 0
                var last = -1
                conn.inputStream.use { input ->
                    temp.outputStream().use { output ->
                        val buf = ByteArray(32768)
                        while (true) {
                            job.ensureActive()
                            val count = input.read(buf)
                            if (count < 0) break
                            check(count <= limit - total)
                            output.write(buf, 0, count)
                            total += count
                            if (size > 0) {
                                val pct = (total * 100L / size).toInt().coerceAtMost(100)
                                if (last != pct) { progress(pct); last = pct }
                            }
                        }
                    }
                }
                check(total > 0 && (size < 0 || size == total))
            }
            job.ensureActive()
            if (scene.kind != MediaKind.VIDEO) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(temp.path, opts)
                if (scene.provider == Provider.WALLHAVEN) normalizePhoto(temp, opts) else checkImage(opts, scene.kind)
            } else {
                java.io.DataInputStream(temp.inputStream()).use {
                    if (scene.provider == Provider.PIXABAY) {
                        check(it.readInt() in 16..temp.length().toInt() && it.readInt() == 0x66747970) // ftyp
                    } else check(it.readInt() == 0x1a45dfa3) // WebM
                }
            }
            check(temp.renameTo(file))
            val cfg = app.glidetv.GlideApp.graph(ctx).homeConfig
            val keep = setOf(scene.id, cfg.saverScene, cfg.wallpaperScene)
            val slide = Landscapes.current(ctx)?.id
            var bytes = 0L
            dir.listFiles().orEmpty().sortedWith(compareByDescending<File> { it.name in keep }
                .thenByDescending { it.name == slide }
                .thenByDescending { it.lastModified() }).forEachIndexed { index, item ->
                bytes += item.length()
                if (index >= 6 || bytes > CACHE_LIMIT) item.delete()
            }
            file
        } finally { temp.delete() }
    }
}
