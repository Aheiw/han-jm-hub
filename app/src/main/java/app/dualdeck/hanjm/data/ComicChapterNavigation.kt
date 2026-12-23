package app.dualdeck.hanjm.data

internal fun adjacentChapter(
    chapters: List<ChapterSummary>,
    currentChapterId: String,
    offset: Int
): ChapterSummary? {
    if (offset != -1 && offset != 1) return null

    val ordered = chapters.sortedBy(ChapterSummary::sortOrder)
    val currentIndex = ordered.indexOfFirst { it.id == currentChapterId }
    if (currentIndex < 0) return null

    return ordered.getOrNull(currentIndex + offset)
}
