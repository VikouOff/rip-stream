package online.vikou.ripstream.lidarr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Against a test Navidrome holding Daft Punk "Veridis Quo" and "Emotion", and
 * Carly Rae Jepsen "Emotion". Runs only with SUBSONIC_URL / SUBSONIC_USER / SUBSONIC_PASS set.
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
        assertEquals("Navidrome", s.ping())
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

    @Test fun wrongPassword() {
        assumeTrue(url.isNotBlank())
        val e = runCatching { Subsonic(url, System.getenv("SUBSONIC_USER").orEmpty(), "nope").ping() }.exceptionOrNull()
        assertEquals(40, (e as Subsonic.SubsonicException).code)
    }
}
