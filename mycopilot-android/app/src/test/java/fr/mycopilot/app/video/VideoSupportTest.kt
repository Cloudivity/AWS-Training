package fr.mycopilot.app.video

import fr.mycopilot.app.data.db.PlatformEntity
import fr.mycopilot.app.data.db.VideoEntity
import fr.mycopilot.app.data.db.VideoStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSupportTest {
    private val udemy = PlatformEntity(id = 1, name = "Udemy", homeUrl = "https://www.udemy.com/", allowedHosts = "udemy.com")
    private val cantrill = PlatformEntity(id = 2, name = "Cantrill", homeUrl = "https://learn.cantrill.io/", allowedHosts = "learn.cantrill.io, sso.teachable.com")

    @Test
    fun platformDetectedFromHost() {
        assertEquals(1L, VideoOpen.platformFor("https://www.udemy.com/course/aws/learn/lecture/42", listOf(udemy, cantrill))?.id)
        assertEquals(2L, VideoOpen.platformFor("https://learn.cantrill.io/courses/1", listOf(udemy, cantrill))?.id)
        assertNull(VideoOpen.platformFor("https://evil-udemy.com/login", listOf(udemy, cantrill)))
    }

    @Test
    fun resolveOpensLocalAndDirectMediaInPlayer() {
        val local = VideoEntity(id = 5, title = "x", localUri = "content://media/1")
        assertEquals(OpenTarget.Player(5), VideoOpen.resolve(local, emptyList()))
        val direct = VideoEntity(id = 6, title = "x", url = "https://cdn.example.com/a/b.mp4?token=1")
        assertEquals(OpenTarget.Player(6), VideoOpen.resolve(direct, emptyList()))
    }

    @Test
    fun resolveOpensPlatformPagesInIntegratedBrowserAtMarker() {
        val v = VideoEntity(id = 7, title = "x", url = "https://www.udemy.com/course/aws/", markerUrl = "https://www.udemy.com/course/aws/learn/lecture/42")
        assertEquals(OpenTarget.Browser(1, "https://www.udemy.com/course/aws/learn/lecture/42"), VideoOpen.resolve(v, listOf(udemy)))
        assertEquals(OpenTarget.Browser(1, "https://www.udemy.com/course/aws/"), VideoOpen.resolve(v, listOf(udemy), resumeAtMarker = false))
        val yt = VideoEntity(id = 8, title = "x", url = "https://www.youtube.com/watch?v=abc")
        assertEquals(OpenTarget.Browser(0, "https://www.youtube.com/watch?v=abc"), VideoOpen.resolve(yt, listOf(udemy)))
    }

    @Test
    fun decodesEvaluateJavascriptResult() {
        val raw = "\"{\\\"pass\\\":true,\\\"user\\\":false}\""
        val o = VideoOpen.decodeJs(raw)!!
        assertTrue(o.getBoolean("pass"))
        assertNull(VideoOpen.decodeJs("null"))
        assertNull(VideoOpen.decodeJs("\"\""))
    }

    @Test
    fun parsesOpenGraphMetadata() {
        val html = """<html><head><title>Fallback</title>
            <meta property="og:title" content="Amazon S3 &amp; Glacier"/>
            <meta name="author" content="Stéphane"/>
            <meta property="og:site_name" content="Udemy"></head></html>"""
        val m = MetadataFetcher.parseHtml(html)
        assertEquals("Amazon S3 & Glacier", m.title)
        assertEquals("Stéphane", m.author)
        assertEquals("Udemy", m.siteName)
        assertEquals("Fallback", MetadataFetcher.parseHtml("<title>Fallback</title>").title)
    }

    @Test
    fun recommendsByAvailableTimeGoalsAndProgressNotEngagement() {
        val today = 20_000L
        val videos = listOf(
            VideoEntity(id = 1, title = "S3 storage classes", durationSec = 900, status = VideoStatus.A_VOIR),
            VideoEntity(id = 2, title = "Cuisine italienne", durationSec = 600, status = VideoStatus.A_VOIR),
            VideoEntity(id = 3, title = "VPC peering", durationSec = 7200, positionMs = 0, status = VideoStatus.EN_COURS),
            VideoEntity(id = 4, title = "IAM policies", durationSec = 1200, status = VideoStatus.VU),
            VideoEntity(id = 5, title = "Route 53", durationSec = 1200, status = VideoStatus.VU, reviewDate = today),
        )
        val s = VideoRecommender.suggest(videos, availableMin = 20, goalTitles = listOf("Certification AWS S3 et stockage"), queueIds = emptyList(), online = true, today = today)
        val ids = s.map { it.video.id }
        assertTrue(ids.first() == 1L || ids.first() == 5L)   // objectif + temps, ou révision prévue
        assertTrue(ids.indexOf(1L) < ids.indexOf(2L).let { if (it < 0) Int.MAX_VALUE else it }) // l'objectif prime
        assertTrue(s.first { it.video.id == 1L }.reasons.any { it.contains("objectif") })
        assertTrue(4L !in ids)                 // déjà vue, pas de révision prévue
        assertTrue(5L in ids)                  // révision prévue aujourd'hui
        val offline = VideoRecommender.suggest(videos, 20, emptyList(), emptyList(), online = false, today = today)
        assertTrue(offline.isEmpty())          // hors ligne : seules les vidéos locales
    }
}
