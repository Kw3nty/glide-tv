package app.glidetv.debloat

import android.content.Context
import app.glidetv.BuildConfig
import app.glidetv.home.fetch
import app.glidetv.home.readBounded
import app.glidetv.util.Logx
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

private const val MANIFEST = "debloat_manifest.json"
private const val DATABASE = "debloat_db.json"
private const val MAX_DB = 3 * 1024 * 1024
private const val MAX_META = 2048

internal class DbManifest(bytes: ByteArray) {
    private val json = JSONObject(bytes.toString(Charsets.UTF_8))
    val timestamp = json.getLong("timestamp")
    val revision = json.getString("revision")
    val size = json.getInt("size")
    private val hash = json.getString("sha256")
    val profiles = json.getInt("profiles")
    val packages = json.getInt("packages")

    init {
        require(bytes.size <= MAX_META && json.getInt("schema") == 1)
        require(revision.matches(Regex("[0-9a-f]{7,40}")) && hash.matches(Regex("[0-9a-f]{64}")))
        require(timestamp in 1..4_102_444_800L && size in 1..MAX_DB)
        require(profiles in 1..2500 && packages in 1..20_000)
    }

    fun verify(bytes: ByteArray): DebloatDb {
        require(bytes.size == size)
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(hash == actual)
        val db = DebloatDb.parse(bytes.toString(Charsets.UTF_8))
        require(db.revision == revision && db.profiles.size == profiles && db.stats.size == packages)
        return db
    }
}

/** A single atomic file keeps metadata and payload together across restarts. */
internal class DebloatStore(
    private val file: File,
    private val asset: (String) -> ByteArray,
    private val replace: (File, File) -> Unit,
    private val download: (String, Int) -> ByteArray,
) {
    private val bundled by lazy { DbManifest(asset(MANIFEST)) }
    private var active: DbManifest? = null
    private var loaded: DebloatDb? = null

    @Synchronized private fun manifest(): DbManifest {
        active?.let { return it }
        // Verify a downloaded snapshot again before allowing it to supersede the APK.
        val saved = runCatching {
            if (!file.isFile) return@runCatching null
            DataInputStream(file.inputStream().buffered()).use { stream ->
                val length = stream.readInt()
                require(length in 1..MAX_META)
                val meta = DbManifest(ByteArray(length).also { stream.readFully(it) })
                if (meta.timestamp <= bundled.timestamp) return@use null
                loaded = meta.verify(readBounded(stream, meta.size))
                meta
            }
        }.getOrNull()
        return (saved ?: bundled).also { active = it }
    }

    @Synchronized fun current(): DebloatDb {
        val meta = manifest()
        return loaded ?: meta.verify(asset(DATABASE)).also { loaded = it }
    }

    // Only the updater writes. Readers keep their current snapshot throughout the download.
    fun refresh(): Boolean {
        val header = download(MANIFEST, MAX_META)
        val next = DbManifest(header)
        val previous = manifest()
        if (next.timestamp <= previous.timestamp) return false
        require(next.profiles * 10 >= previous.profiles * 9 && next.packages * 10 >= previous.packages * 9)
        val data = download(DATABASE, next.size)
        val verified = next.verify(data)
        val temp = File(file.parentFile, file.name + ".tmp")
        try {
            temp.outputStream().use { output ->
                val stream = DataOutputStream(output)
                stream.writeInt(header.size)
                stream.write(header)
                stream.write(data)
                stream.flush()
                output.fd.sync()
            }
            synchronized(this) {
                replace(temp, file)
                active = next
                loaded = verified
            }
        } finally {
            temp.delete()
        }
        return true
    }
}

internal class DebloatUpdates(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("cleanyourtv", Context.MODE_PRIVATE)
    private val store = DebloatStore(File(context.noBackupFilesDir, "cleanyourtv.db"),
        { name -> context.assets.open(name).use { it.readBytes() } },
        { temp, destination -> android.system.Os.rename(temp.path, destination.path) },
        { name, max -> fetch("https://raw.githubusercontent.com/${BuildConfig.UPDATE_REPO}/cleanyourtv/$name", max) })
    private val lock = Mutex()
    enum class Status { IDLE, CHECKING, CURRENT, UPDATED, FAILED }
    private val latest = MutableStateFlow(Status.IDLE)
    val status = latest.asStateFlow()

    var automatic: Boolean
        get() = prefs.getBoolean("auto", true)
        set(value) = prefs.edit().putBoolean("auto", value).apply()

    fun current(): DebloatDb = try {
        store.current()
    } catch (e: Exception) {
        Logx.e("CleanYourTV: database unavailable", e)
        DebloatDb("—", emptyList(), emptyMap())
    }

    fun check(manual: Boolean = false) {
        scope.launch(Dispatchers.IO) {
            if (!lock.tryLock()) return@launch
            try {
                val now = System.currentTimeMillis()
                if (!manual && (!automatic || !due(now, prefs.getLong("checked", 0)))) return@launch
                prefs.edit().putLong("checked", now).apply()
                latest.value = Status.CHECKING
                latest.value = if (store.refresh()) Status.UPDATED else Status.CURRENT
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logx.w("CleanYourTV: keeping local recommendations", e)
                latest.value = Status.FAILED
            } finally {
                lock.unlock()
            }
        }
    }

    companion object {
        fun due(now: Long, last: Long) = last <= 0 || now < last || now - last >= 86_400_000L
    }
}
