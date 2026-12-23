package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HanimeAccountProfileTest {
    @Test fun profileIncludesTheUpstreamAvatarCountsAndJoinedLabel() {
        val profile = HanimeManagementParser.profile(
            """
                <a id="user-modal-trigger" href="/user/7"></a>
                <input name="name" value="  Demo  ">
                <input id="email" value="  demo@example.test  " disabled>
                <div class="profile-sub-stats-id">ID: 7</div>
                <img id="playlist-avatar" src="/avatars/7.jpg">
                <div class="profile-sub-stats-new-line">37 subscribers 12 videos</div>
                <span id="user-modal-created"> Joined January 2026 </span>
            """.trimIndent(),
            "7"
        )

        assertEquals("7", profile.owner)
        assertEquals("Demo", profile.name)
        assertEquals("demo@example.test", profile.email)
        assertEquals("${HANIME_HOME_URL}avatars/7.jpg", profile.avatar)
        assertEquals("Joined January 2026", profile.joinedLabel)
        assertEquals(37, profile.subscriberCount)
        assertEquals(12, profile.videoCount)
    }

    @Test fun missingOptionalProfileSummaryKeepsTheOlderAccountPageReadable() {
        val profile = HanimeManagementParser.profile(
            """
                <a id="user-modal-trigger" href="/user/7"></a>
                <input name="name" value="Demo">
                <input name="email" value="demo@example.test">
                <span id="user-modal-created"> </span>
            """.trimIndent(),
            "7"
        )

        assertEquals("", profile.avatar)
        assertNull(profile.joinedLabel)
        assertEquals(0, profile.subscriberCount)
        assertEquals(0, profile.videoCount)
    }

    @Test fun anotherMembersSummaryCannotBeShownAsTheCurrentAccount() {
        val result = runCatching {
            HanimeManagementParser.profile(
                """
                    <a id="user-modal-trigger" href="/user/7"></a>
                    <input name="name" value="Other member">
                    <div class="profile-sub-stats-id">ID: 8</div>
                    <div class="profile-sub-stats-new-line">99 subscribers 55 videos</div>
                """.trimIndent(),
                "7"
            )
        }

        assertTrue(result.isFailure)
    }
}
