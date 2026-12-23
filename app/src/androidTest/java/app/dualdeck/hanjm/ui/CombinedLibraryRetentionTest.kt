package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import app.dualdeck.hanjm.data.ComicLibraryStore
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.HanimeAccountSnapshot
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.JmMember
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

class CombinedLibraryRetentionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun returningFromCloudFavoriteRetainsLoadedPagesAndExactListPosition() {
        verifyRetainedReturn(history = false)
    }

    @Test
    fun returningFromCloudHistoryRetainsLoadedPagesAndExactListPosition() {
        verifyRetainedReturn(history = true)
    }

    private fun verifyRetainedReturn(history: Boolean) {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val libraryName = "library-retention-${UUID.randomUUID()}"
        val library = ComicLibraryStore(context.getSharedPreferences(libraryName, 0))
        val state = CombinedLibraryState()
        val cloud = FixtureCloud()
        val detail = mutableStateOf<String?>(null)
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            if (detail.value != null) {
                Column {
                    Text("Opened ${detail.value}")
                    TextButton(onClick = { detail.value = null }) { Text("Back to library") }
                }
            } else {
                holder.SaveableStateProvider("favorites") {
                    CombinedLibrary(
                        modifier = Modifier.fillMaxSize(),
                        history = history,
                        library = library,
                        video = { detail.value = it.title },
                        comic = { detail.value = it.title },
                        retained = state,
                        cloud = cloud
                    )
                }
            }
        }

        compose.waitUntil(5_000) {
            cloud.videoPages.contains(1) && cloud.comicPages.contains(1) &&
                compose.onAllNodes(hasText("V1-1")).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(hasText("C1-1")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("combined-library-list").performScrollToIndex(60)
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("加载更多")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("加载更多").performClick()
        compose.waitUntil(5_000) {
            cloud.videoPages.contains(2) && cloud.comicPages.contains(2) &&
                compose.onAllNodes(hasText("V2-1")).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(hasText("C2-1")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("combined-library-list").performScrollToIndex(110)
        compose.onNodeWithText("V2-26").assertExists()
        val before = scrollPosition()
        compose.onNode(hasClickAction() and hasText("V2-26")).performClick()
        compose.onNodeWithText("Opened V2-26").assertExists()

        compose.onNodeWithText("Back to library").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("V2-26")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(before, scrollPosition(), 0.0001f)
        assertEquals(listOf(1, 2), cloud.videoPages.toList())
        assertEquals(listOf(1, 2), cloud.comicPages.toList())
    }

    @Test
    fun switchingHanimeAccountReloadsCloudPagesForTheNewOwner() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val library = ComicLibraryStore(context.getSharedPreferences("library-account-switch-${UUID.randomUUID()}", 0))
        val cloud = FixtureCloud(HanimeAccountSnapshot(resolved = true, owner = "first", revision = 1))
        compose.setContent {
            CombinedLibrary(
                modifier = Modifier.fillMaxSize(),
                history = false,
                library = library,
                video = {},
                comic = {},
                cloud = cloud
            )
        }

        compose.waitUntil(5_000) {
            cloud.videoOwners.contains("first") &&
                compose.onAllNodes(hasText("Vfirst-1-1")).fetchSemanticsNodes().isNotEmpty()
        }
        cloud.videoAccountSession.value = HanimeAccountSnapshot(
            resolved = true,
            owner = "second",
            revision = 2
        )
        compose.waitUntil(5_000) {
            cloud.videoOwners.contains("second") &&
                compose.onAllNodes(hasText("Vsecond-1-1")).fetchSemanticsNodes().isNotEmpty()
        }

        assertEquals(listOf("first", "second"), cloud.videoOwners.toList())
        assertEquals(listOf(1, 1), cloud.videoPages.toList())
        assertEquals(0, compose.onAllNodes(hasText("Vfirst-1-1")).fetchSemanticsNodes().size)
    }

    private fun scrollPosition(): Float {
        val node = compose.onNodeWithTag("combined-library-list").fetchSemanticsNode()
        return checkNotNull(node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange))
            .value()
    }

    private class FixtureCloud(
        initialSession: HanimeAccountSnapshot = HanimeAccountSnapshot()
    ) : CombinedLibraryCloud {
        override val member = MutableStateFlow<JmMember?>(JmMember("fixture"))
        override val videoAccountSession = MutableStateFlow(initialSession)
        val videoPages = CopyOnWriteArrayList<Int>()
        val comicPages = CopyOnWriteArrayList<Int>()
        val videoOwners = CopyOnWriteArrayList<String>()
        override suspend fun videoOwner() = videoAccountSession.value.owner ?: "fixture"
        override suspend fun videoPage(owner: String, history: Boolean, page: Int): Pair<List<HanimeVideoItem>, Int> {
            videoOwners += owner
            videoPages += page
            val prefix = if (owner == "fixture") "" else "$owner-"
            return (1..30).map { index ->
                HanimeVideoItem("v$owner-$page-$index", "V$prefix$page-$index", "")
            } to 2
        }

        override suspend fun comicPage(
            owner: JmMember, history: Boolean, page: Int
        ): Pair<List<ComicSummary>, Boolean> {
            comicPages += page
            return (1..30).map { index ->
                ComicSummary("c$page-$index", "C$page-$index", emptyList(), emptyList(), "")
            } to (page == 1)
        }
    }
}
