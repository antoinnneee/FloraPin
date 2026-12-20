package com.florapin.app.detail

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.florapin.app.capture.PhotoStyle
import com.florapin.app.data.FloraDatabase
import com.florapin.app.data.FlowerEntity
import com.florapin.app.network.auth.SessionManager
import com.florapin.app.ui.theme.FloraPinTheme
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PhotoEditorRotationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun editorSurvivesRotationDuringAnalysisAndConfirmation() {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "editor-rotation").toFile()
        val db = Room.inMemoryDatabaseBuilder(context, FloraDatabase::class.java).build()
        val reads = AtomicInteger()
        val service = GalleryPhotoEnhancement(context) {
            reads.incrementAndGet()
            GalleryPhotoEnhancement.LocalGallery("alice", db, dir)
        }
        lateinit var editor: PhotoEditorViewModel
        val scenario = compose.activityRule.scenario
        fun attach(dark: Boolean) {
            scenario.onActivity { activity ->
                activity.setContent {
                    FloraPinTheme(darkTheme = dark) {
                        val vm = viewModel<PhotoEditorViewModel> { PhotoEditorViewModel(service) }
                        editor = vm
                        if (vm.target != null) PhotoEnhancementDialog(vm)
                    }
                }
            }
            compose.waitForIdle()
        }
        fun rotate(landscape: Boolean) {
            val expected = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            scenario.onActivity {
                it.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            compose.waitUntil(10_000) { context.resources.configuration.orientation == expected }
            // Le composant de test, contrairement à MainActivity, n'installe pas son propre setContent.
            scenario.recreate()
            attach(landscape)
        }
        try {
            val file = File(dir, "portrait.jpg")
            val bitmap = Bitmap.createBitmap(120, 320, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.rgb(90, 60, 105))
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it)) }
            bitmap.recycle()
            val id = runBlocking { db.flowerDao().insert(FlowerEntity(imagePath = file.path, createdAt = 1L)) }
            attach(false)
            val initial = editor
            runBlocking {
                SessionManager.storageLock.withLock {
                    compose.runOnIdle { editor.open(EditablePhoto(id)) }
                    compose.onNodeWithText("FENet Nano V9.1").assertIsDisplayed()
                    val session = checkNotNull(editor.session)
                    rotate(true)
                    assertSame(initial, editor)
                    assertSame(session, editor.session)
                }
            }
            val session = checkNotNull(editor.session)
            fun waitForRender() {
                compose.waitUntil(30_000) {
                    session.confirmation != null && session.comparison?.settings == session.settings.value
                }
            }
            waitForRender()
            compose.onNodeWithText("Naturel").assertIsSelected()
            compose.onNodeWithText("Restauration seule").performClick()
            waitForRender()
            val pure = checkNotNull(session.comparison).improved.readBytes()
            compose.onNodeWithText("Sublimé").performClick()
            compose.onNodeWithContentDescription("Intensité").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
            waitForRender()
            compose.onNodeWithText("Appliquer").assertIsNotEnabled()
            assertEquals(session.comparison?.original, session.comparison?.improved)
            compose.onNodeWithContentDescription("Intensité").performSemanticsAction(SemanticsActions.SetProgress) { it(65f) }
            waitForRender()
            compose.onNodeWithContentDescription("Curseur de comparaison")
                .performSemanticsAction(SemanticsActions.SetProgress) { it(.25f) }
            compose.runOnIdle { session.position.scale = 2.5f }
            val approved = checkNotNull(session.comparison).improved.readBytes()
            assertTrue(!pure.contentEquals(approved))
            rotate(false)
            assertSame(session, editor.session)
            assertEquals(PhotoStyle.VIVID, session.settings.value.style)
            assertEquals(65, session.settings.value.intensity)
            assertEquals(2.5f, session.position.scale)
            assertEquals(.75f, session.position.divider)
            assertEquals(1, reads.get())
            compose.onNodeWithText("Sublimé").assertIsSelected()
            compose.onNodeWithText("65 %").assertIsDisplayed()
            runBlocking {
                SessionManager.storageLock.withLock {
                    compose.onNodeWithText("Appliquer").performClick()
                    rotate(true)
                    assertTrue(session.saving)
                    compose.onNodeWithText("Enregistrement…").performScrollTo().assertIsNotEnabled()
                }
            }
            compose.waitUntil(10_000) { editor.target == null }
            assertEquals(2, reads.get())
            val saved = File(checkNotNull(runBlocking { db.flowerDao().getById(id) }).imagePath)
            assertTrue(approved.contentEquals(saved.readBytes()))
        } finally {
            scenario.close()
            db.close()
            dir.deleteRecursively()
        }
    }
}
