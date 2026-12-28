package app.glidetv

import app.glidetv.home.HomeLayout
import app.glidetv.home.HomePreset
import app.glidetv.home.Landscapes
import app.glidetv.home.Place
import app.glidetv.home.readBounded
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedsTest {
    @Test fun allPresetsKeepTheirKeys() {
        assertEquals(HomeLayout.GLIDE, HomePreset.of("glide")?.layout)
        for (key in listOf("dock", "oled", "glass", "cinema", "zen", "metro", "rows")) {
            assertEquals(key, HomePreset.of(key)?.key)
        }
    }

    @Test fun slideshowVisitsEveryPhotoOnceBeforeReturningToOfflineImage() {
        val indices = generateSequence(0, Landscapes::next).take(Landscapes.count + 1).toList()
        assertEquals((0..Landscapes.count).toList(), indices)
        assertEquals(0, Landscapes.next(indices.last()))
        assertEquals(0, Landscapes.next(9999))
    }

    @Test fun rotationCanBeStoppedAndHandlesClockChanges() {
        assertFalse(Landscapes.due(90_000, 1, 0))
        assertFalse(Landscapes.due(90_000, 0, 1))
        assertFalse(Landscapes.due(60_099, 100, 1))
        assertTrue(Landscapes.due(60_100, 100, 1))
        assertTrue(Landscapes.due(99, 100, 15))
    }

    @Test fun boundedStreamChecksActualSizeEvenWithoutContentLength() {
        val data = ByteArray(32_769) { it.toByte() }
        assertArrayEquals(data, readBounded(data.inputStream(), data.size))
        assertThrows(IllegalStateException::class.java) { readBounded(data.inputStream(), data.size - 1) }
    }

    @Test fun storedCityRoundTripsAndRejectsBrokenCoordinates() {
        val city = Place("Санкт-Петербург", 59.94, 30.31)
        assertEquals(city, Place.decode(city.encode()))
        for (bad in listOf(null, "", "NaN|3|X", "|", "92|18|X", "25|181|X", "0|0| ")) {
            assertNull(Place.decode(bad))
        }
    }
}
