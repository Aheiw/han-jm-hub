package app.dualdeck.hanjm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HanimeResumeTitleTest {
    @Test
    fun emptyAndControlOnlyTitlesAreIgnored() {
        assertNull(sanitizeHanimeResumeTitle(null))
        assertNull(sanitizeHanimeResumeTitle(" \n\t\u0000 "))
    }

    @Test
    fun whitespaceAndControlCharactersCollapseToSingleSpaces() {
        assertEquals(
            "A Hanime page",
            sanitizeHanimeResumeTitle(" \tA\n\u0000 Hanime  page \r")
        )
        assertEquals("ab", sanitizeHanimeResumeTitle("a\u202Eb"))
    }

    @Test
    fun titleNormalizationStopsAfterTheBoundedInputPrefix() {
        assertNull(
            sanitizeHanimeResumeTitle(
                "\u202E".repeat(HANIME_RESUME_TITLE_MAX_CODE_POINTS) + "ignored"
            )
        )
    }

    @Test
    fun titleIsLimitedByCodePointsWithoutSplittingSurrogatePairs() {
        val title = "a".repeat(HANIME_RESUME_TITLE_MAX_CODE_POINTS - 1) + "😀tail"
        val sanitized = sanitizeHanimeResumeTitle(title)

        assertEquals("a".repeat(HANIME_RESUME_TITLE_MAX_CODE_POINTS - 1) + "😀", sanitized)
        assertEquals(
            HANIME_RESUME_TITLE_MAX_CODE_POINTS,
            sanitized!!.codePointCount(0, sanitized.length)
        )
        assertEquals(
            "a".repeat(HANIME_RESUME_TITLE_MAX_CODE_POINTS - 1),
            sanitizeHanimeResumeTitle("a".repeat(HANIME_RESUME_TITLE_MAX_CODE_POINTS - 1) + " \u202Eb")
        )
    }

    @Test
    fun titleIsAvailableOnlyForItsAllowedResumeUrl() {
        val pageUrl = "https://www.hanime1.me/watch?v=123"

        assertEquals("A page", hanimeResumeTitleForUrl(" A page ", pageUrl, pageUrl))
        assertNull(
            hanimeResumeTitleForUrl(
                title = "A page",
                titleUrl = pageUrl,
                resumeUrl = "https://hanime1.me/watch?v=456"
            )
        )
        assertNull(
            hanimeResumeTitleForUrl(
                title = "A page",
                titleUrl = "https://attacker.invalid/",
                resumeUrl = "https://attacker.invalid/"
            )
        )
    }
}
