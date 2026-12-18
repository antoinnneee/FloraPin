package com.florapin.app.capture

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 28)
class CameraScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun nativeCamera_canCancelAndReturnsOriginalPhoto() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val savedPhoto = AtomicReference<Uri?>(null)
        var cancel = true
        val registry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                val intent = contract.createIntent(context, input)
                assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, intent.action)
                val output = checkNotNull(intent.clipData).getItemAt(0).uri
                assertEquals("content", output.scheme)
                assertTrue(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
                if (cancel) {
                    dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                    return
                }
                val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
                try {
                    checkNotNull(context.contentResolver.openOutputStream(output)).use {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it))
                    }
                } finally {
                    bitmap.recycle()
                }
                dispatchResult(requestCode, Activity.RESULT_OK, null)
            }
        }
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = registry
        }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                CameraScreen(onPhotoSaved = savedPhoto::set)
            }
        }
        try {
            compose.onNodeWithText("Caméra du téléphone").performClick()
            compose.runOnIdle {
                assertNull(savedPhoto.get())
                cancel = false
            }
            compose.onNodeWithText("FENet Nano V8.3").assertDoesNotExist()
            compose.onNodeWithText("Caméra du téléphone").performClick()
            compose.waitUntil(15_000) { savedPhoto.get() != null }
            compose.runOnIdle {
                val photo = File(checkNotNull(savedPhoto.get()?.path))
                val bounds = readBounds(photo)
                assertEquals(64, bounds.outWidth)
                assertEquals(48, bounds.outHeight)
            }
        } finally {
            savedPhoto.get()?.path?.let { File(it).delete() }
        }
    }
}
