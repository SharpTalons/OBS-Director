package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class LateFixesTest {
    private val dir: File = Files.createTempDirectory("late").toFile()
    private val video = PhoneVideo("r.mkv", "c", "j", quality = "720", path = File(dir, "videos/c.mp4").path, savedUri = "content://x/1",
        photos = listOf(PhotoBlock("p", File(dir, "videos/photo-1.jpg").path, fromMs = 0, toMs = 1000)))

    @Before fun start() {
        PhoneVideos.root = dir
        PhoneVideos.deleteSaved = {}
        PhoneVideos.forTests(here = emptyList(), waiting = listOf(video))
    }

    /** A video tied to its clip again takes its projects, which must be loaded by then. */
    @Test fun theProjectsAreReadBeforeTheVideosAreTied() {
        val app = File("src/main/java/dev/sharptalons/obsdirector/DirectorApp.kt").readText()
        val projects = app.indexOf("StudioProjects.init(this)")
        val videos = app.indexOf("PhoneVideos.init(this)")
        assertTrue(projects >= 0 && videos >= 0 && projects < videos)
    }

    @Test fun aVideoWaitingToBeCopiedBackKeepsItsClipsProjectsAndPhotos() {
        assertEquals(setOf("c"), PhoneVideos.clipIds())
        assertEquals(setOf(video.photos.single().path), PhoneVideos.photoFiles().second)
    }

    @Test fun deletedWhileItIsBeingCopiedBackItStaysDeleted() {
        val copying = CountDownLatch(1)
        val carryOn = CountDownLatch(1)
        val slow = object : InputStream() {
            private val of = ByteArrayInputStream(ByteArray(4))
            override fun read(): Int { copying.countDown(); carryOn.await(2, TimeUnit.SECONDS); return of.read() }
        }
        val back = thread { PhoneVideos.bringBack(video, { true }) { slow } }
        assertTrue(copying.await(2, TimeUnit.SECONDS))
        val gone = thread { PhoneVideos.delete(video.key) }
        // the delete, a tap on the screen, doesn't wait for the copy
        gone.join(1000)
        assertFalse(gone.isAlive)
        carryOn.countDown()
        back.join(3000); gone.join(3000)
        assertFalse(video.key in PhoneVideos.videos.value)
        assertFalse(File(video.path).exists())
        // and a copy-back asked for after the delete does nothing
        PhoneVideos.bringBack(video, { true }) { ByteArrayInputStream(ByteArray(4)) }
        assertFalse(video.key in PhoneVideos.videos.value)
        assertFalse(File(video.path).exists())
    }
}
