package online.vikou.ripstream.lidarr

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Same fixtures and expectations as tests/test_media_sources.py (server side), so
 * both readers stay in step. The network test runs tests/links-media.tsv (Instagram and
 * Facebook rows are skipped there: they refuse the JVM's TLS client, not Android's):
 *
 *   RIPSTREAM_NET_TESTS=1 ./gradlew :app:testReleaseUnitTest --tests '*MediaSourcesTest*'
 */
class MediaSourcesTest {
    private val root = File("..").canonicalFile
    private val fix = File(root, "tests/media-fixtures")

    private fun rows(name: String) = File(fix, name).readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

    @Test fun originalSounds() {
        val wrong = rows("original-titles.tsv").filter { (kind, name) -> MediaSources.isOriginal(name) != (kind == "original") }
        assertTrue("misread: $wrong", wrong.isEmpty())
    }

    @Test fun fixtures() {
        val bad = mutableListOf<String>()
        for ((fixture, parser, vid, expect) in rows("expected.tsv")) {
            val raw = File(fix, fixture).readText()
            val r = when (parser) {
                "tiktok" -> MediaSources.parseTiktok(raw)
                "youtube" -> MediaSources.parseYoutube(raw)
                "instagram" -> MediaSources.parseInstagram(JSONObject(raw))
                else -> MediaSources.parseFacebook(raw, vid.ifBlank { null })
            }
            val ok = when {
                expect.startsWith("song:") -> r != null && r.found && "${r.artist} - ${r.title}" == expect.removePrefix("song:")
                expect.startsWith("original:") -> r != null && !r.found && r.isOriginal && expect.removePrefix("original:") in r.title
                else -> r != null && !r.found && !r.isOriginal
            }
            if (!ok) bad += "$fixture: wanted $expect, got $r"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun songCard() {
        val card = MediaSources.parseTiktok(File(fix, "tiktok-songcard.html").readText())!!.card
        assertEquals(mapOf("apple" to "1562168036", "spotify" to "7G3RTfztBkLI3BPq3PZsty"), card)
        assertTrue(MediaSources.parseTiktok(File(fix, "tiktok-original.html").readText())!!.card.isEmpty())
        assertEquals(Triple("La Plaie", "Josman", "J.O.\$"), MediaSources.parseItunes(JSONObject(File(fix, "itunes-lookup.json").readText())))
        assertEquals(Triple("La Plaie", "Josman", ""), MediaSources.parseSpotifyEmbed(File(fix, "spotify-embed.html").readText()))
    }

    @Test fun platforms() {
        val cases = mapOf(
            "https://www.tiktok.com/@a/video/123" to "tiktok", "https://vm.tiktok.com/ZMabc/" to "tiktok",
            "https://www.youtube.com/shorts/pwabL95B1Do" to "youtube", "https://www.youtube.com/watch?v=pwabL95B1Do" to null,
            "https://www.instagram.com/reel/Ddx35bfJUz1/" to "instagram", "https://www.instagram.com/someartist/" to null,
            "https://www.facebook.com/reel/1161564823070427" to "facebook", "https://www.facebook.com/SabrinaCarpenter" to null,
            "https://www.facebook.com/share/r/1EbYfYfqfc/" to "facebook", "https://fb.watch/abc/" to "facebook",
            "https://x.com/user/status/1" to "x", "https://x.com/user" to null, "https://t.co/abc" to "x",
            "https://www.reddit.com/r/music/comments/abc/x/" to "reddit", "https://redd.it/abc" to "reddit",
            "https://clips.twitch.tv/Abc" to "twitch", "https://www.twitch.tv/someone" to null,
            "https://www.snapchat.com/@a/spotlight/W7" to "snapchat", "https://open.spotify.com/track/1" to null,
        )
        cases.forEach { (url, p) -> assertEquals(url, p, MediaSources.platformOf(url)) }
        assertEquals("3995220183536192757", MediaSources.instagramPk("Ddx35bfJUz1").toString())
        assertTrue(MediaSources.isShortLink("https://vm.tiktok.com/ZS6Jo6kvW/"))
        assertTrue(MediaSources.isShortLink("https://www.instagram.com/share/BAUhb3UAa6"))
        assertTrue(!MediaSources.isShortLink("https://www.tiktok.com/@a/video/1"))
    }

    @Test fun messages() {
        val orig = MediaSources.Result("tiktok", "TikTok", "post", isOriginal = true, title = "original sound - me", artist = "me")
        assertEquals("This TikTok post uses an original sound, no song to download (original sound - me)", MediaSources.noSongReason(orig))
        val x = MediaSources.Result("x", "X", "post")
        assertEquals("X doesn't say which song is in this video, so there's no song to download", MediaSources.noSongReason(x))
        val song = MediaSources.Result("tiktok", "TikTok", "post", found = true, artist = "Sabrina Carpenter", title = "Espresso")
        assertEquals("Song from TikTok post: Sabrina Carpenter - Espresso", MediaSources.describe(song))
    }

    /** Live: the shared test links, read on this machine the way the phone reads them. */
    @Test fun links() {
        assumeTrue(System.getenv("RIPSTREAM_NET_TESTS") == "1")
        val out = StringBuilder("ok\tlabel\texpected\tread\n")
        var failed = 0
        File(root, "tests/links-media.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
            val (label, expect, link) = line.split('\t')
            if (MediaSources.platformOf(link) in setOf("instagram", "facebook") || "instagram.com/share" in link || "facebook.com/share" in link) {
                // Instagram and Facebook refuse the desktop JVM's TLS client (they answer Android's and
                // Python's): these links are checked on the emulator and by tests/linktest.py.
                out.append("-\t$label\t$expect\tskipped on the JVM\n"); return@forEach
            }
            var read: String; var ok: Boolean
            try {
                val m = LinkResolver.resolve(link) as Music.Track
                read = "Song from ${m.from}: ${m.song.artist} - ${m.song.title}"
                ok = expect.startsWith("song:") && read.lowercase().contains(expect.removePrefix("song:").lowercase())
            } catch (e: MediaSources.NoSong) {
                read = e.result.reason
                ok = if (expect == "original") e.result.isOriginal else expect == "nosong" && "doesn't say" in read
            } catch (e: Exception) {
                read = "✗ ${e.javaClass.simpleName}: ${e.message}"; ok = false
            }
            if (!ok) failed++
            out.append("${if (ok) "✓" else "✗"}\t$label\t$expect\t$read\n")
            println("${if (ok) "OK " else "NO "} ${label.padEnd(34)} $read")
        }
        File("build/media-links.tsv").writeText(out.toString())
        assertEquals("links that failed (see app/build/media-links.tsv)", 0, failed)
    }
}
