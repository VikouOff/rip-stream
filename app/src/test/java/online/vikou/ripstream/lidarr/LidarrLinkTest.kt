package online.vikou.ripstream.lidarr

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Network test: every link of tests/links.tsv + tests/links-extra.tsv through the
 * phone's link reader, then (if LIDARR_URL/LIDARR_KEY are set) found in Lidarr.
 * Nothing is added to Lidarr. Report: app/build/lidarr-links.tsv
 *
 *   RIPSTREAM_NET_TESTS=1 LIDARR_URL=http://127.0.0.1:8686 LIDARR_KEY=… ./gradlew :app:testReleaseUnitTest --tests '*LidarrLinkTest*'
 */
class LidarrLinkTest {
    @Test fun links() {
        assumeTrue(System.getenv("RIPSTREAM_NET_TESTS") == "1")
        val root = File("..").canonicalFile
        val rows = listOf("tests/links.tsv", "tests/links-extra.tsv").flatMap { File(root, it).readLines() }
            .filter { it.isNotBlank() }.map { it.split('\t', limit = 2) }
        val url = System.getenv("LIDARR_URL").orEmpty(); val key = System.getenv("LIDARR_KEY").orEmpty()
        val lidarr = if (url.isNotBlank()) Lidarr(LidarrConfig(url, key)) else null
        val out = StringBuilder("ok\tlabel\tread on the phone\tin Lidarr\n")
        for ((label, link) in rows) {
            var ok = false; var read: String; var found = ""
            try {
                val m = LinkResolver.resolve(link)
                read = "${m.kind}: ${m.label}" + if (m is Music.Playlist) " (${m.songs.size} songs)" else ""
                ok = true
                if (lidarr != null) {
                    found = when (m) {
                        is Music.Artist -> lidarr.findArtist(m.name, m.mbid)?.optString("artistName")?.let { "artist $it" }
                        is Music.Album -> lidarr.findAlbum(m.title, m.artist, m.mbid)?.let { "album ${it.optString("title")} / ${it.getJSONObject("artist").optString("artistName")}" }
                        is Music.Track -> LinkResolver.albumOf(m.song)?.let { (al, ar) -> lidarr.findAlbum(al, ar)?.let { "album ${it.optString("title")} / ${it.getJSONObject("artist").optString("artistName")}" } ?: "album '$al' NOT FOUND" }
                        is Music.Playlist -> m.songs.take(3).mapNotNull { s -> LinkResolver.albumOf(s)?.let { (al, ar) -> lidarr.findAlbum(al, ar)?.optString("title") } }.let { "${it.size}/3 first albums found: ${it.joinToString()}" }
                    } ?: "NOT FOUND"
                    ok = !found.contains("NOT FOUND")
                }
            } catch (e: Exception) { read = "✗ ${e.message}" }
            out.append("${if (ok) "✓" else "✗"}\t$label\t$read\t$found\n")
            println("${if (ok) "OK " else "NO "} ${label.padEnd(28)} $read | $found")
        }
        File("build/lidarr-links.tsv").writeText(out.toString())
    }
}
