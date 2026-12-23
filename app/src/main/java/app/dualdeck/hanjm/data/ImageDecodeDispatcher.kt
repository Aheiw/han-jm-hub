package app.dualdeck.hanjm.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val imageDecodeDispatcher = Dispatchers.Default.limitedParallelism(2)

internal suspend fun <T> withImageDecodeLimit(block: () -> T): T =
    withContext(imageDecodeDispatcher) {
        block()
    }
