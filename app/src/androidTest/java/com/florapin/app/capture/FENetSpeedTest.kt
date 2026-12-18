package com.florapin.app.capture

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FENetSpeedTest {
    @Test
    fun measureRestoration() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fenetBenchmark") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val width = 480
        val height = 320
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            Color.rgb((x / 3 + y / 4) % 256, (x + y) % 256, (index * 37) % 256)
        }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        try {
            for (model in FENetModel.entries) {
                repeat(4) { iteration ->
                    val start = SystemClock.elapsedRealtime()
                    val restored = FENet.restore(context, model, bitmap) {}
                    val elapsed = SystemClock.elapsedRealtime() - start
                    assertEquals(width, restored.width)
                    assertEquals(height, restored.height)
                    restored.recycle()
                    Log.i("FENetSpeed", "model=$model iteration=$iteration ms=$elapsed")
                }
            }
        } finally {
            bitmap.recycle()
        }
    }
}
