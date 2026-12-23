package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HanimeSubscriptionsTest {
    @Test fun parsesUniqueSubscribedArtistsWithHttpsAvatarsInUpstreamOrder() {
        val html = """
            <div class="subscriptions-nav">
              <div class="subscriptions-artist-card">
                <img src="/decorative.svg"><img src="/avatars/artist-one.jpg">
                <div class="card-mobile-title"> Studio One </div>
              </div>
              <div class="subscriptions-artist-card">
                <img src="/decorative.svg">
                <img src="https://images.example.test/artist-two.webp">
                <div class="card-mobile-title">Studio Two</div>
              </div>
              <div class="subscriptions-artist-card">
                <img src="/decorative.svg">
                <img src="http://images.example.test/insecure.jpg">
                <div class="card-mobile-title">Insecure</div>
              </div>
              <div class="subscriptions-artist-card">
                <img src="/decorative.svg">
                <img src="https://127.0.0.1/avatar.jpg">
                <div class="card-mobile-title">Local address</div>
              </div>
              <div class="subscriptions-artist-card">
                <img src="/decorative.svg"><img src="/avatars/duplicate.jpg">
                <div class="card-mobile-title">Studio One</div>
              </div>
            </div>
            <div class="other-content">
              <div class="subscriptions-artist-card">
                <img src="/decorative.svg"><img src="/outside.jpg">
                <div class="card-mobile-title">Not subscribed</div>
              </div>
            </div>
        """.trimIndent()

        assertEquals(
            listOf(
                HanimeSubscribedArtist("Studio One", "https://hanime1.me/avatars/artist-one.jpg"),
                HanimeSubscribedArtist("Studio Two", "https://images.example.test/artist-two.webp")
            ),
            HanimeSubscriptionParser.parseArtists(html)
        )
    }

    @Test fun subscriptionPageRetainsArtistDirectoryAndIndependentlyParsesVideoCards() {
        val html = """
            <a id="user-modal-trigger" href="/user/91"></a>
            <div class="subscriptions-nav">
              <div class="subscriptions-artist-card">
                <img src="/decorative.svg"><img data-src="/artists/studio.jpg">
                <div class="card-mobile-title">Studio</div>
              </div>
            </div>
            <div class="content-padding-new">
              <div class="video-item-container">
                <a class="video-link" href="/watch?v=123"><img class="main-thumb" src="/covers/123.jpg"></a>
                <div class="title">New video</div>
              </div>
            </div>
        """.trimIndent()

        val result = HanimeSiteParser.parseAccountList(html, "91", subscriptions = true)

        assertEquals(listOf("123"), result.items.map(HanimeVideoItem::videoCode))
        assertEquals(
            listOf(HanimeSubscribedArtist("Studio", "https://hanime1.me/artists/studio.jpg")),
            result.subscribedArtists
        )
        assertTrue(HanimeSiteParser.parseAccountList(
            """<a id="user-modal-trigger" href="/user/91"></a>
                <div class="horizontal-row"><div class="subscriptions-artist-card">
                <div class="card-mobile-title">Wrong section</div></div></div>""",
            "91",
            subscriptions = true
        ).subscribedArtists.isEmpty())
    }
}
