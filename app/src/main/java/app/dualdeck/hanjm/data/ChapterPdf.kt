package app.dualdeck.hanjm.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.OutputStream
import kotlin.math.roundToInt

internal object ChapterPdf {
    suspend fun read(input: ParcelFileDescriptor, folder: File): Int = input.use {
        PdfRenderer(input).use { renderer ->
            require(renderer.pageCount > 0)
            repeat(renderer.pageCount) { index ->
                currentCoroutineContext().ensureActive()
                renderer.openPage(index).use { page ->
                    val scale = minOf(2.5, 2048.0 / maxOf(page.width, page.height))
                    val bitmap = Bitmap.createBitmap(
                        (page.width * scale).roundToInt().coerceAtLeast(1),
                        (page.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888
                    )
                    try {
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        File(folder, "$index.page").outputStream().buffered().use { stream ->
                            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream))
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            renderer.pageCount
        }
    }

    suspend fun write(count: Int, output: OutputStream, file: (Int) -> File) {
        val pdf = PdfDocument()
        try {
            repeat(count) { index ->
                currentCoroutineContext().ensureActive()
                val path = file(index).absolutePath
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = imageSampleSize(bounds.outWidth, bounds.outHeight, 1600, 4_000_000)
                }
                val bitmap = checkNotNull(BitmapFactory.decodeFile(path, options))
                try {
                    val info = PdfDocument.PageInfo.Builder(bitmap.width, bitmap.height, index + 1).create()
                    val page = pdf.startPage(info)
                    try {
                        page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                    } finally {
                        pdf.finishPage(page)
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            pdf.writeTo(output)
        } finally {
            pdf.close()
        }
    }
}
