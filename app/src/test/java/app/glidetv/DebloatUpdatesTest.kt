package app.glidetv

import app.glidetv.debloat.DbManifest
import app.glidetv.debloat.DebloatDb
import app.glidetv.debloat.DebloatStore
import app.glidetv.debloat.DebloatUpdates
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

class DebloatUpdatesTest {
    @get:Rule val folder = TemporaryFolder()
    private val saved get() = File(folder.root, "cleanyourtv.db")
    private val requests = mutableListOf<String>()
    private val old = snapshot("1111111", 10)
    private var remote = snapshot("2222222", 20)
    private val manifest = "debloat_manifest.json"
    private val database = "debloat_db.json"

    private fun snapshot(revision: String, timestamp: Long, change: (String) -> String = { it }): Map<String, ByteArray> {
        val json = change("""{"revision":"$revision","profiles":[{"id":"sample","title":"TV","os":"Android","brand":"sample","keys":[],"pkgs":[["com.example.one",1,""]]}],"packages":{"com.example.one":{"a":1,"c":0,"n":""}}}""")
        val data = json.toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        val meta = """{"revision":"$revision","schema":1,"timestamp":$timestamp,"profiles":1,"packages":1,"size":${data.size},"sha256":"$hash"}"""
        return mapOf("debloat_db.json" to data, "debloat_manifest.json" to meta.toByteArray())
    }

    private var diskFull = false
    private fun store(bundle: Map<String, ByteArray> = old) = DebloatStore(saved, bundle::getValue, { tmp, dest ->
        if (diskFull) throw IOException("disk full")
        Files.move(tmp.toPath(), dest.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }) { name, limit ->
        requests += name
        val data = remote[name] ?: throw IOException("offline")
        require(data.size <= limit)
        data
    }

    @Test fun bundledSnapshotIsCompleteAndConsistent() {
        val assets = File("src/main/assets")
        val meta = DbManifest(File(assets, manifest).readBytes())
        val db = meta.verify(File(assets, database).readBytes())
        assertTrue(db.profiles.size >= 472)
        assertTrue(db.stats.size >= 2000)
    }

    @Test fun dailyChecksTolerateClockChanges() {
        assertTrue(DebloatUpdates.due(5, 0))
        assertFalse(DebloatUpdates.due(86_400_099, 100))
        assertTrue(DebloatUpdates.due(86_400_100, 100))
        assertTrue(DebloatUpdates.due(99, 100))
    }

    @Test fun installsAndReusesVerifiedSnapshotOffline() {
        val store = store()
        val before = store.current()
        assertTrue(store.refresh())
        assertEquals("1111111", before.revision)
        assertEquals("2222222", store.current().revision)
        assertEquals(listOf(manifest, database), requests)
        remote = emptyMap()
        assertEquals("2222222", store().current().revision)
        assertThrows(IOException::class.java) { store.refresh() }
        assertEquals("2222222", store.current().revision)
    }

    @Test fun skipsPayloadForSameAndOlderRevisions() {
        val store = store()
        remote = old
        assertFalse(store.refresh())
        remote = snapshot("0000000", 5)
        assertFalse(store.refresh())
        assertEquals(listOf(manifest, manifest), requests)
        assertFalse(saved.exists())
    }

    @Test fun brokenCacheFallsBackAndNewApkTakesPrecedence() {
        assertTrue(store().refresh())
        assertEquals("3333333", store(snapshot("3333333", 30)).current().revision)
        val bytes = saved.readBytes()
        saved.writeBytes(bytes.copyOf(bytes.size - 1))
        assertEquals("1111111", store().current().revision)
        assertTrue(store().refresh())
        assertEquals("2222222", store().current().revision)
    }

    @Test fun corruptOrIncompleteUpdatePreservesPreviousDatabase() {
        val store = store()
        assertTrue(store.refresh())
        val valid = saved.readBytes()
        remote = snapshot("3333333", 30) + (database to old.getValue(database))
        assertThrows(IllegalArgumentException::class.java) { store.refresh() }
        remote = snapshot("3333333", 30) - database
        assertThrows(IOException::class.java) { store.refresh() }
        remote = snapshot("3333333", 30) { it.replace("\"a\":1", "\"a\":2") }
        assertThrows(IllegalArgumentException::class.java) { store.refresh() }
        assertArrayEquals(valid, saved.readBytes())
        assertEquals("2222222", store.current().revision)
    }

    @Test fun failedReplacementKeepsOldFileAndAllowsRetry() {
        val store = store()
        assertTrue(store.refresh())
        remote = snapshot("3333333", 30)
        diskFull = true
        assertThrows(IOException::class.java) { store.refresh() }
        assertEquals("2222222", store.current().revision)
        assertEquals("2222222", store().current().revision)
        assertFalse(File(folder.root, "cleanyourtv.db.tmp").exists())
        diskFull = false
        assertTrue(store.refresh())
        assertEquals("3333333", store().current().revision)
    }

    @Test fun rejectsUnsupportedOrOversizedMetadataBeforeDownload() {
        for ((key, value) in listOf("schema" to 2, "size" to -1, "size" to 3_145_729, "profiles" to 0)) {
            val meta = JSONObject(remote.getValue(manifest).decodeToString()).put(key, value)
            assertThrows(IllegalArgumentException::class.java) { DbManifest(meta.toString().toByteArray()) }
        }
    }

    @Test fun rejectsInvalidPackageIdentifiersAndDuplicateRows() {
        val text = old.getValue(database).decodeToString()
        assertThrows(IllegalArgumentException::class.java) { DebloatDb.parse(text.replace("com.example.one", "not a package")) }
        val row = """["com.example.one",1,""]"""
        assertThrows(IllegalArgumentException::class.java) { DebloatDb.parse(text.replace(row, "$row,$row")) }
        assertThrows(IllegalArgumentException::class.java) { DebloatDb.parse(text.replace(row, row.replace(",1,", ",2,"))) }
    }
}
