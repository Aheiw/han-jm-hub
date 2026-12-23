package app.dualdeck.hanjm.data

import io.github.jukomu.jmcomic.api.model.JmImage
import okhttp3.OkHttpClient

internal object RepositoryDebugFixtures {
    @Volatile var comicSearch: (suspend (String, Int, ComicFilters) -> ComicSearchPage)? = null
    @Volatile var comicAlbum: (suspend (String) -> ComicDetail)? = null
    @Volatile var comicChapterImages: (suspend (String) -> List<JmImage>)? = null
    @Volatile var comicHotTags: (suspend () -> List<String>)? = null
    @Volatile var hanimeClient: OkHttpClient? = null
}
