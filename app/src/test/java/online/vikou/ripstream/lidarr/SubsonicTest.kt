package online.vikou.ripstream.lidarr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Against a test Subsonic server (Navidrome, gonic...) holding Daft Punk "Veridis Quo" and
 * "Emotion", Carly Rae Jepsen "Emotion", and "Bulk Artist - Bulk Song 001".."300".
 * Runs only with SUBSONIC_URL / SUBSONIC_USER / SUBSONIC_PASS set (SUBSONIC_TYPE: default Navidrome).
 */
class SubsonicTest {
    private val url = System.getenv("SUBSONIC_URL").orEmpty()
    private fun server() = Subsonic(url, System.getenv("SUBSONIC_USER").orEmpty(), System.getenv("SUBSONIC_PASS").orEmpty())

    @Test fun cleanTitle() {
        assertEquals("Touch", LinkResolver.cleanTitle("Touch (feat. Paul Williams)"))
        assertEquals("Wonderful Christmastime", LinkResolver.cleanTitle("Wonderful Christmastime (Edited Version / Remastered 2011)"))
        assertEquals("Song", LinkResolver.cleanTitle("Song - 2011 Remaster"))
    }

    @Test fun findAndSave() {
        assumeTrue(url.isNotBlank())
        val s = server()
        assertEquals(System.getenv("SUBSONIC_TYPE") ?: "Navidrome", s.ping())
        val veridis = s.find(Song("Veridis Quo", "Daft Punk", "Discovery"))
        assertNotNull(veridis)
        // two songs called "Emotion": the artist decides
        val carly = s.find(Song("Emotion", "Carly Rae Jepsen"))
        assertNotNull(carly)
        assertNotEquals(carly, s.find(Song("Emotion", "Daft Punk", "Human After All")))
        assertNull("artist must match", s.find(Song("Emotion", "Muse")))
        val id = s.savePlaylist("Rip Stream test", "", listOf(veridis!!), public = false)
        assertEquals(id, s.savePlaylist("Rip Stream test", id, listOf(veridis), public = true))
    }

    /** More songs than one request carries (batches of 120), order kept, saved twice. */
    @Test fun bigPlaylist() {
        assumeTrue(url.isNotBlank())
        val s = server()
        val ids = (1..300).map { n -> s.find(Song("Bulk Song %03d".format(n), "Bulk Artist")) }
        assertEquals(0, ids.count { it == null })
        val want = ids.filterNotNull().reversed()
        val id = s.savePlaylist("Rip Stream big", "", want, public = false)
        assertEquals(want, s.playlistSongs(id))
        // saving again replaces the songs, it doesn't add them twice
        assertEquals(id, s.savePlaylist("Rip Stream big", id, want.take(250), public = false))
        assertEquals(want.take(250), s.playlistSongs(id))
    }

    @Test fun wrongPassword() {
        assumeTrue(url.isNotBlank())
        val e = runCatching { Subsonic(url, System.getenv("SUBSONIC_USER").orEmpty(), "nope").ping() }.exceptionOrNull()
        assertEquals(40, (e as Subsonic.SubsonicException).code)
    }
}
