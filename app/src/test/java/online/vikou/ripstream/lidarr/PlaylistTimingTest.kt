package online.vikou.ripstream.lidarr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a shared playlist is (re)built on the music server: until every song is there,
 *  for 24 h after Lidarr last brought new tracks, at most every 10 min unless new tracks came. */
class PlaylistTimingTest {
    private val now = System.currentTimeMillis() / 1000.0
    private val songs = listOf(Song("A", "X"), Song("B", "X"), Song("C", "X"))
    private fun job(
        done: Int = 1, plDone: Int = 1, doneAgo: Double = 60.0, syncedAgo: Double = 60.0,
        ids: List<String> = listOf("1", "", ""), status: String = "running", kind: String = "playlist",
    ) = LJob(id = "j", input = "x", kind = kind, status = status, done = done, total = 3, songs = songs, songIds = ids,
        plDone = plDone, plSynced = now - syncedAgo, doneAt = now - doneAgo)

    @Test fun firstSyncRightAway() = assertTrue(LidarrJobs.playlistDue(job(plDone = -1, syncedAgo = now)))
    @Test fun newTracksSyncRightAway() = assertTrue(LidarrJobs.playlistDue(job(done = 2, plDone = 1)))
    @Test fun nothingNewWaitsTenMinutes() {
        assertFalse(LidarrJobs.playlistDue(job(syncedAgo = 300.0)))
        assertTrue(LidarrJobs.playlistDue(job(syncedAgo = 601.0)))   // the music server may have scanned since
    }
    @Test fun keepsTryingFor24h() {
        assertTrue(LidarrJobs.playlistWaiting(job(doneAgo = 23 * 3600.0, status = "done")))
        assertFalse(LidarrJobs.playlistWaiting(job(doneAgo = 25 * 3600.0, status = "done")))
    }
    @Test fun stopsWhenComplete() = assertFalse(LidarrJobs.playlistWaiting(job(ids = listOf("1", "2", "3"))))
    @Test fun notForFailedOrOtherJobs() {
        assertFalse(LidarrJobs.playlistWaiting(job(status = "failed")))
        assertFalse(LidarrJobs.playlistWaiting(job(kind = "album")))
    }
}
