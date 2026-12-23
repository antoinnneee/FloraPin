package com.florapin.app.gallery

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.florapin.app.data.FlowerEntity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GalleryMissingImageTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun missingImageShowsPlaceholderAndPossibleDuplicate() {
        show(FlowerEntity(imagePath = "", createdAt = 123, remoteImageMissing = true), duplicate = true)
        compose.onNodeWithText("Image indisponible").assertExists()
        compose.onNodeWithText("Doublon possible").assertExists()
    }

    @Test
    fun pendingImageDoesNotShowDuplicate() {
        show(FlowerEntity(imagePath = "", createdAt = 123, mediaPendingDownload = true))
        compose.onNodeWithText("Photo en attente").assertExists()
        compose.onNodeWithText("Doublon possible").assertDoesNotExist()
    }

    @Test
    fun listItemShowsCompactIconAndDuplicateLabel() {
        compose.setContent {
            MaterialTheme {
                FlowerListItem(
                    flower = FlowerEntity(imagePath = "", createdAt = 123, remoteImageMissing = true),
                    selected = false,
                    hasUnreadComment = false,
                    syncEnabled = true,
                    onClick = {},
                    onLongClick = {},
                    possibleDuplicate = true,
                )
            }
        }
        compose.onNodeWithContentDescription("Image indisponible").assertExists()
        compose.onNodeWithText("Doublon possible").assertExists()
    }

    private fun show(flower: FlowerEntity, duplicate: Boolean = false) {
        compose.setContent {
            MaterialTheme {
                FlowerThumbnail(
                    flower = flower, selected = false, hasUnreadComment = false, syncEnabled = true,
                    onClick = {}, onLongClick = {}, possibleDuplicate = duplicate,
                )
            }
        }
    }
}
