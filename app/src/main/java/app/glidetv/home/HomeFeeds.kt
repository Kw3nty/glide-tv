package app.glidetv.home

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.glidetv.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt

/** Запросы выполняются только в Dispatchers.IO. Адреса и пределы размера задаёт приложение. */
internal fun fetch(url: String, limit: Int): ByteArray {
    val connection = URL(url).openConnection() as HttpsURLConnection
    return try {
        connection.connectTimeout = 5000
        connection.readTimeout = 8000
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", "GlideTV/AndroidTV")
        check(connection.responseCode == 200 && connection.contentLength <= limit)
        connection.inputStream.use { readBounded(it, limit) }
    } finally {
        connection.disconnect()
    }
}

internal fun readBounded(stream: InputStream, limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val n = stream.read(buffer)
        if (n < 0) return out.toByteArray()
        check(n <= limit - out.size())
        out.write(buffer, 0, n)
    }
}

/** Индексы 1–20 позволяют показать уже загруженный фон версии 0.4.0 до следующей смены. */
object Landscapes {
    private val legacy = listOf(
        "1519681393784-d120267933ba", "1501785888041-af3ef285b470", "1511300636408-a63a89df3482",
        "1470252649378-9c29740c9fa8", "1501854140801-50d01698950b", "1470770841072-f978cf4d019e",
        "1465101162946-4377e57745c3", "1518837695005-2083093ee35b", "1500534314209-a25ddb2bd429",
        "1472214103451-9374bd1c798e", "1464822759023-fed622ff2c3b", "1507525428034-b723cf961d3e",
        "1478719059408-592965723cbc", "1500534623283-312aade485b7", "1473448912268-2022ce9509d8",
        "1469474968028-56623f02e42e", "1470770903676-69b98201ea1c", "1454496522488-7a8e488e8606",
        "1500530855697-b586d89ba3ee", "1510312305653-8ed496efae75",
    )
    private val lock = Mutex()
    private fun state(ctx: Context) = ctx.getSharedPreferences("wallhaven_slides", Context.MODE_PRIVATE)
    internal fun current(ctx: Context): Scene? = state(ctx).let { Scene.decode(it.getString("scene", null), it.getString("id", null)) }

    fun next(index: Int): Int = if (index in 21 until Int.MAX_VALUE) index + 1 else 21

    fun due(now: Long, last: Long, minutes: Int): Boolean = minutes > 0 && last > 0 &&
        (now < last || now - last >= minutes * 60_000L)

    private fun options(ctx: Context) = BitmapFactory.Options().apply {
        inScaled = false
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (am.isLowRamDevice || am.memoryClass <= 64) inSampleSize = 2
    }

    fun local(ctx: Context): Bitmap = BitmapFactory.decodeResource(ctx.resources, R.drawable.peaks, options(ctx))

    fun cached(ctx: Context, index: Int): Bitmap? {
        val file = if (index in 1..legacy.size) File(ctx.cacheDir, "landscapes/${legacy[index - 1]}.jpg")
            else if (index > legacy.size) File(ctx.cacheDir, "scenes/${current(ctx)?.id ?: return null}") else return null
        return if (file.isFile) BitmapFactory.decodeFile(file.path, options(ctx)) else null
    }

    suspend fun load(ctx: Context, index: Int, saver: Boolean): Bitmap? = lock.withLock {
        val prefs = state(ctx)
        try {
            val saved = if (!saver && prefs.getInt("index", -1) == index) current(ctx) else null
            val scene = saved ?: run {
                val page = prefs.getInt("page", 1)
                val result = Wallhaven.search("slides", page)
                val offset = prefs.getInt("offset", 0)
                val item = result.scenes.getOrNull(offset)
                val advance = offset + 1 >= result.scenes.size
                prefs.edit().putInt("page", if (advance) result.next?.offset?.plus(1) ?: 1 else page)
                    .putInt("offset", if (advance) 0 else offset + 1).apply()
                item ?: return@withLock null
            }
            val file = Commons.file(ctx, scene) {}
            currentCoroutineContext().ensureActive()
            val bitmap = checkNotNull(BitmapFactory.decodeFile(file.path, options(ctx)))
            if (!saver) prefs.edit().putInt("index", index).putString("id", scene.id).putString("scene", scene.encode()).apply()
            bitmap
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }
}

data class Place(val name: String, val latitude: Double, val longitude: Double, val region: String = "") {
    init {
        require(name.isNotBlank() && latitude in -90.0..90.0 && longitude in -180.0..180.0)
    }
    fun encode() = "$latitude|$longitude|$name"

    companion object {
        fun decode(s: String?): Place? = runCatching {
            val parts = s.orEmpty().split('|', limit = 3)
            Place(parts[2], parts[0].toDouble(), parts[1].toDouble())
        }.getOrNull()
    }
}

data class Conditions(val temperature: Int, val code: Int, val stale: Boolean = false)

object Weather {
    private fun json(url: String) = JSONObject(String(fetch(url, 128 * 1024), Charsets.UTF_8))

    fun find(query: String, language: String): List<Place> {
        val name = URLEncoder.encode(query.trim().take(100), "UTF-8")
        val lang = if (language == "ru") "ru" else "en"
        val rows = json("https://geocoding-api.open-meteo.com/v1/search?name=$name&count=8&language=$lang")
            .optJSONArray("results") ?: return emptyList()
        return List(rows.length()) { index ->
            val item = rows.getJSONObject(index)
            val region = listOf(item.optString("admin1"), item.optString("country"))
                .filter { it.isNotBlank() && it != item.getString("name") }.joinToString(", ")
            Place(item.getString("name"), item.getDouble("latitude"), item.getDouble("longitude"), region)
        }
    }

    fun current(context: Context, city: Place): Conditions? {
        val cache = context.getSharedPreferences("home_weather", Context.MODE_PRIVATE)
        val key = city.encode()
        val age = System.currentTimeMillis() - cache.getLong("time", 0)
        val cached = if (key == cache.getString("place", null) && age in 0L..6 * 3600_000L)
            Conditions(cache.getInt("temp", 0), cache.getInt("code", 0)) else null
        if (cached != null && age < 30 * 60_000L) return cached
        return try {
            val current = json("https://api.open-meteo.com/v1/forecast?latitude=${city.latitude}" +
                "&longitude=${city.longitude}&current=temperature_2m,weather_code").getJSONObject("current")
            val result = Conditions(current.getDouble("temperature_2m").roundToInt(), current.getInt("weather_code"))
            cache.edit().putString("place", key).putInt("temp", result.temperature).putInt("code", result.code)
                .putLong("time", System.currentTimeMillis()).apply()
            result
        } catch (_: Exception) {
            cached?.copy(stale = true)
        }
    }
}
