package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HanimeSiteParserTest {
    @Test
    fun recognizesSiteVerificationPagesWithoutTreatingOrdinaryPagesAsBlocked() {
        val challenge = """
            <!doctype html>
            <html><head><title>Just a moment...</title></head>
            <body><div id="cf-chl-widget">Checking your browser</div></body></html>
        """.trimIndent()
        val ordinary = """
            <!doctype html>
            <html><head><title>Han1me</title></head>
            <body><div class="home-rows-videos-wrapper">Videos</div></body></html>
        """.trimIndent()

        assertTrue(HanimeSiteParser.isAccessChallenge(challenge))
        assertTrue(!HanimeSiteParser.isAccessChallenge(ordinary))
    }

    @Test
    fun parsesStandardSearchCardsAndPageCount() {
        val html = """
            <input id="skip-page-input" oninput="validateNumberInput(this, 1, 7)">
            <div class="content-padding-new">
              <div class="horizontal-card-item">
                <a href="/watch?v=12345"></a>
                <div class="title">Example title</div>
                <div class="thumb-container">
                  <div class="duration">08:21</div>
                  <div class="stat-item">Reviews</div>
                  <div class="stat-item">1.2万次</div>
                </div>
                <div class="subtitle"><a>Example studio</a><span class="subtitle-time">2026-12-17</span></div>
                <img src="/covers/12345.jpg">
              </div>
            </div>
        """.trimIndent()

        val result = HanimeSiteParser.parseSearchPage(html, "https://hanime1.me/search?page=1")

        assertEquals(7, result.totalPages)
        assertEquals(1, result.items.size)
        assertEquals(
            HanimeVideoItem(
                videoCode = "12345",
                title = "Example title",
                coverUrl = "https://hanime1.me/covers/12345.jpg",
                duration = "08:21",
                views = "1.2万次",
                artist = "Example studio",
                uploadTime = "2026-12-17"
            ),
            result.items.single()
        )
    }

    @Test
    fun parsesSimplifiedSearchCards() {
        val html = """
            <div class="home-rows-videos-wrapper">
              <a href="/watch?v=67890">
                <div class="video-card-inner"><div class="hidden-xs">12月10日</div></div>
                <img data-src="/covers/67890.jpg">
                <div class="home-rows-videos-title">Simplified title</div>
              </a>
            </div>
        """.trimIndent()

        val result = HanimeSiteParser.parseSearchPage(html, "https://hanime1.me/")

        assertEquals(1, result.totalPages)
        assertEquals("67890", result.items.single().videoCode)
        assertEquals("Simplified title", result.items.single().title)
        assertEquals("https://hanime1.me/covers/67890.jpg", result.items.single().coverUrl)
        assertEquals("12月10日", result.items.single().uploadTime)
    }

    @Test
    fun extractsDetailMetadataAndSortedVideoSources() {
        val html = """
            <div id="shareBtn-title">Detail title</div>
            <div class="video-details-wrapper">
              <div><div><div>觀看次數：3.2万次 2026-02-03</div></div></div>
              <div class="video-caption-text">A short description.</div>
            </div>
            <video id="player" poster="/covers/detail.jpg">
              <source size="720" type="video/mp4" src="/media/clip-720p.mp4">
              <source size="1080" type="video/mp4" src="//cdn.hanime1.me/media/clip-1080p.mp4">
            </video>
            <div class="single-video-tag"><a href="/search?query=test">#sample (12)</a></div>
        """.trimIndent()

        val result = HanimeSiteParser.parseVideoDetail(html, "24680")

        assertEquals("Detail title", result.title)
        assertEquals("https://hanime1.me/covers/detail.jpg", result.coverUrl)
        assertEquals("3.2万次", result.views)
        assertEquals("2026-02-03", result.uploadTime)
        assertEquals("A short description.", result.introduction)
        assertEquals(listOf("sample"), result.tags)
        assertEquals(listOf("1080P", "720P"), result.sources.map(HanimeVideoSource::quality))
        assertEquals(
            "https://cdn.hanime1.me/media/clip-1080p.mp4",
            result.sources.first().url
        )
    }

    @Test
    fun extractsLegacyScriptSourceAndRejectsNonHanimeVideoLinks() {
        val html = """
            <div id="shareBtn-title">Legacy detail</div>
            <div id="player-div-wrapper">
              <script>const source = 'https://cdn.hanime1.me/media/legacy.m3u8';</script>
            </div>
        """.trimIndent()

        val result = HanimeSiteParser.parseVideoDetail(html, "13579")

        assertEquals("自动", result.sources.single().quality)
        assertEquals("https://cdn.hanime1.me/media/legacy.m3u8", result.sources.single().url)
        assertEquals("13579", HanimeSiteParser.videoCodeFromUrl("https://hanime1.me/watch?v=13579"))
        assertNull(HanimeSiteParser.videoCodeFromUrl("https://hanime1.me.evil/watch?v=13579"))
        assertNull(HanimeSiteParser.videoCodeFromUrl("http://hanime1.me/watch?v=13579"))
        assertTrue(result.tags.isEmpty())
    }

    @Test
    fun onlyKeepsTrustedHttpsHanimeMediaHosts() {
        val html = """
            <div id="shareBtn-title">Source security</div>
            <video id="player">
              <source size="1080" src="https://cdn.hanime1.me:443/media/good-1080p.mp4">
              <source size="720" src="https://WWW.HANIME1.ME/media/good-720p.mp4">
              <source size="480" src="/media/good-480p.mp4">
              <source size="360" src="http://cdn.hanime1.me/media/http.mp4">
              <source size="240" src="https://hanime1.me.evil/media/evil.mp4">
              <source size="144" src="https://evil.example/media/evil.mp4">
              <source size="120" src="https://127.0.0.1/media/local-ip.mp4">
              <source size="96" src="https://[::1]/media/local-ipv6.mp4">
              <source size="72" src="https://localhost/media/localhost.mp4">
              <source size="48" src="https://cdn.hanime1.me:8443/media/bad-port.mp4">
              <source size="24" src="https://user:password@cdn.hanime1.me/media/userinfo.mp4">
            </video>
        """.trimIndent()

        val result = HanimeSiteParser.parseVideoDetail(html, "24680")

        assertEquals(
            listOf(
                "https://cdn.hanime1.me:443/media/good-1080p.mp4",
                "https://WWW.HANIME1.ME/media/good-720p.mp4",
                "https://hanime1.me/media/good-480p.mp4"
            ),
            result.sources.map(HanimeVideoSource::url)
        )
    }

    @Test
    fun rejectsUntrustedLegacyScriptSource() {
        val html = """
            <div id="shareBtn-title">Untrusted legacy source</div>
            <div id="player-div-wrapper">
              <script>const source = 'https://cdn.hanime1.me:9443/media/legacy.m3u8';</script>
            </div>
        """.trimIndent()

        val result = HanimeSiteParser.parseVideoDetail(html, "13579")

        assertTrue(result.sources.isEmpty())
    }

    @Test
    fun rewritesLegacyHanimeCdnNodesToTheUpstreamPreferredHost() {
        val html = """
            <div id="shareBtn-title">CDN playback</div>
            <video id="player">
              <source size="1080" src="https://t26.cdn2020.com/media/clip-1080p.mp4">
              <source size="720" src="//t30.cdn2020.com/media/clip-720p.mp4">
              <source size="480" src="https://t12.cdn2020.com/media/clip-480p.mp4">
              <source size="360" src="https://t33.cdn2020.com.evil.example/media/evil.mp4">
              <source size="240" src="https://evil.cdn2020.com/media/untrusted-240p.mp4">
            </video>
        """.trimIndent()

        val result = HanimeSiteParser.parseVideoDetail(html, "24680")

        assertEquals(
            listOf(
                "https://t33.cdn2020.com/media/clip-1080p.mp4",
                "https://t33.cdn2020.com/media/clip-720p.mp4",
                "https://t33.cdn2020.com/media/clip-480p.mp4"
            ),
            result.sources.map(HanimeVideoSource::url)
        )
    }

    @Test
    fun acceptsHanimeRelayAndKnownMediaCdnHostsButRejectsLookalikes() {
        val html = """
            <div id="shareBtn-title">Trusted media origins</div>
            <video id="player">
              <source size="1080" src="/jmpres/stream/master.m3u8">
              <source size="720" src="https://vdownload.hembed.com/media/video-720p.mp4">
              <source size="480" src="https://1497203185.rsc.cdn77.org/media/video-480p.mp4">
              <source size="360" src="http://vdownload.hembed.com/media/insecure.mp4">
              <source size="240" src="https://vdownload.hembed.com.attacker.invalid/media/lookalike.mp4">
              <source size="120" src="https://1497203185.rsc.cdn77.org:8443/media/bad-port.mp4">
            </video>
        """.trimIndent()

        val result = HanimeSiteParser.parseVideoDetail(html, "24680")

        assertEquals(
            listOf(
                "https://hanime1.me/jmpres/stream/master.m3u8",
                "https://vdownload.hembed.com/media/video-720p.mp4",
                "https://1497203185.rsc.cdn77.org/media/video-480p.mp4"
            ),
            result.sources.map(HanimeVideoSource::url)
        )
    }

    @Test
    fun acceptsKnownMediaCdnFromLegacyScriptFallback() {
        val html = """
            <div id="shareBtn-title">Legacy CDN playback</div>
            <div id="player-div-wrapper">
              <script>const source = 'https://vdownload.hembed.com/media/legacy.m3u8';</script>
            </div>
        """.trimIndent()

        val result = HanimeSiteParser.parseVideoDetail(html, "13579")

        assertEquals(
            "https://vdownload.hembed.com/media/legacy.m3u8",
            result.sources.single().url
        )
    }
}
