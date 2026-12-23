package app.dualdeck.hanjm.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class ComicBatchTest {
    @Test fun screenshotIsReadLocallyAndRepeatedIdsAreMerged() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("number-test", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(800, 380, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 72f }
            canvas.drawText("12345678", 60f, 130f, paint)
            canvas.drawText("12345678", 60f, 280f, paint)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertEquals(listOf("12345678"), recognizeIds(context, Uri.fromFile(file)))
        } finally {
            bitmap.recycle()
            file.delete()
        }
    }
}
