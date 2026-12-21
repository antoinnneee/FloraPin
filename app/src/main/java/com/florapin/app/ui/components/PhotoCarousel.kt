package com.florapin.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/**
 * Carrousel d'images horizontal (une « page » par photo). Un appui ouvre la
 * visionneuse plein écran avec zoom, partage, téléchargement et commentaires.
 *
 * @param previewModels modèles légers affichés dans le carrousel (miniatures).
 * @param fullModels modèles pleine résolution ouverts en plein écran (par défaut
 *   identiques à [previewModels]).
 */
@Composable
fun PhotoCarousel(
    previewModels: List<Any?>,
    modifier: Modifier = Modifier,
    fullModels: List<Any?> = previewModels,
    contentScale: ContentScale = ContentScale.Crop,
    contentDescription: String? = null,
    viewerTitle: String? = null,
    viewerSubtitle: String? = null,
    viewerCommentCount: Int? = null,
    viewerCommentsContent: (@Composable () -> Unit)? = null,
    viewerDetailsContent: (@Composable () -> Unit)? = null,
) {
    if (previewModels.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { previewModels.size })
    var viewerStart by remember { mutableStateOf<Int?>(null) }

    Box(modifier = modifier) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            AsyncImage(
                model = previewModels[page],
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { viewerStart = page },
            )
        }
        // Compteur « 2 / 5 » en haut à droite (le bas porte les actions du feed).
        if (previewModels.size > 1) {
            Surface(
                color = Color.Black.copy(alpha = 0.45f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
            ) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${previewModels.size}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }

    viewerStart?.let { start ->
        FullscreenPhotoViewer(
            models = fullModels,
            startIndex = start,
            onDismiss = { viewerStart = null },
            thumbnailModels = previewModels,
            title = viewerTitle,
            subtitle = viewerSubtitle,
            commentCount = viewerCommentCount,
            commentsContent = viewerCommentsContent,
            detailsContent = viewerDetailsContent,
        )
    }
}
