package app.glidetv.home

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.glidetv.R
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt

/** Запросы выполняются только в Dispatchers.IO. Адреса и пределы размера задаёт приложение. */
private fun fetch(url: String, limit: Int): ByteArray {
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

/** Только проверенные пейзажи: случайная выдача фотосервиса для семейного экрана не подходит. */
object Landscapes {
    private val photos = listOf(
        "1519681393784-d120267933ba", "1501785888041-af3ef285b470", "1511300636408-a63a89df3482",
        "1470252649378-9c29740c9fa8", "1501854140801-50d01698950b", "1470770841072-f978cf4d019e",
        "1465101162946-4377e57745c3", "1518837695005-2083093ee35b", "1500534314209-a25ddb2bd429",
        "1472214103451-9374bd1c798e", "1464822759023-fed622ff2c3b", "1507525428034-b723cf961d3e",
        "1478719059408-592965723cbc", "1500534623283-312aade485b7", "1473448912268-2022ce9509d8",
        "1469474968028-56623f02e42e", "1470770903676-69b98201ea1c", "1454496522488-7a8e488e8606",
        "1500530855697-b586d89ba3ee", "1510312305653-8ed496efae75",
    )
    private const val MAX_BYTES = 2 * 1024 * 1024
    const val CACHE_COUNT = 5
    val count get() = photos.size

    fun next(index: Int): Int = if (index in 0 until count) index + 1 else 0

    fun due(now: Long, last: Long, minutes: Int): Boolean = minutes > 0 && last > 0 &&
        (now < last || now - last >= minutes * 60_000L)

    private fun options(ctx: Context) = BitmapFactory.Options().apply {
        inScaled = false
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (am.isLowRamDevice || am.memoryClass <= 64) inSampleSize = 2
    }

    fun local(ctx: Context): Bitmap = BitmapFactory.decodeResource(ctx.resources, R.drawable.peaks, options(ctx))

    fun cached(ctx: Context, index: Int): Bitmap? {
        val id = photos.getOrNull(index - 1) ?: return null
        return if (File(ctx.cacheDir, "landscapes/$id.jpg").exists()) load(ctx, index) else null
    }

    @Synchronized
    fun load(ctx: Context, index: Int): Bitmap? {
        val id = photos.getOrNull(index - 1) ?: return null
        return try {
            val dir = File(ctx.cacheDir, "landscapes").apply { mkdirs() }
            val file = File(dir, "$id.jpg")
            val bytes = if (file.isFile && file.length() in 1..MAX_BYTES.toLong()) file.readBytes() else
                fetch("https://images.unsplash.com/photo-$id?w=1920&h=1080&fit=crop&q=82&fm=jpg", MAX_BYTES)
            val opts = options(ctx).apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            check(opts.outWidth in 1..1920 && opts.outHeight in 1..1080)
            opts.inJustDecodeBounds = false
            val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts))
            runCatching {
                if (!file.exists()) {
                    dir.listFiles().orEmpty().filter { it.extension == "jpg" }
                        .sortedByDescending { it.lastModified() }.drop(CACHE_COUNT - 1).forEach { it.delete() }
                    val tmp = File(dir, "incoming")
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(file)) tmp.delete()
                }
                file.setLastModified(System.currentTimeMillis())
            }
            bitmap
        } catch (_: Exception) {
            File(ctx.cacheDir, "landscapes/$id.jpg").delete()
            null
        }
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
