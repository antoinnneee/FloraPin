package com.florapin.app.map

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.florapin.app.BuildConfig
import com.florapin.app.R
import com.florapin.app.ui.theme.FloraPinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style

@RunWith(AndroidJUnit4::class)
class FlowerMapTest {
    @get:Rule val compose = createComposeRule()

    private val map = mutableStateOf<MapLibreMap?>(null)
    private val home = LatLng(44.155, 4.055)
    private var opened: FlowerMarker? = null
    // Par défaut, le test n'a besoin ni du réseau ni des polices de MapTiler.
    private val live = InstrumentationRegistry.getArguments().getString("live") == "true"

    @Test
    fun lightGroupAtMaximumZoom() = checkGroup(MapStyle.BRIGHT, MAX_MAP_ZOOM.toDouble())

    @Test
    fun darkGroupFromOverview() = checkGroup(MapStyle.DARK, 5.0)

    @Test
    fun lightWheel() = checkWheel(MapStyle.BRIGHT)

    @Test
    fun darkWheel() = checkWheel(MapStyle.DARK)

    private fun checkWheel(style: MapStyle) {
        val pictures = listOf(
            R.drawable.avatar_default_bee, R.drawable.avatar_default_cat,
            R.drawable.avatar_default_butterfly, R.drawable.avatar_default_fox,
            R.drawable.avatar_default_frog, R.drawable.avatar_default_owl,
            R.drawable.avatar_default_dog,
        )
        val members = pictures.mapIndexed { index, image ->
            FlowerMarker(index.toLong(), home.latitude, home.longitude, thumbnailModel = image)
        }
        val single = FlowerMarker(10, home.latitude + 0.0015, home.longitude, thumbnailModel = R.drawable.avatar_default_rabbit)
        showMap(style, 16.0) { members + single }
        compose.waitUntil(if (live) 65000 else 10000) {
            runCatching { compose.onNodeWithText("+2").fetchSemanticsNode() }.isSuccess
        }
        compose.waitUntil(5000) {
            compose.runOnUiThread { map.value?.style?.getImage(single.photoIcon) != null }
        }
        compose.onNodeWithContentDescription("Ouvrir la photo 1").performClick()
        compose.runOnIdle { assertTrue(opened in members) }
        val point = compose.runOnIdle {
            val pos = map.value!!.projection.toScreenLocation(LatLng(single.latitude, single.longitude))
            Offset(pos.x, pos.y - with(compose.density) { 26.dp.toPx() })
        }
        compose.onRoot().performTouchInput { click(point) }
        compose.waitUntil(3000) { opened == single }
        compose.onNodeWithText("+2").performClick()
        compose.onNodeWithText("7 photos").assertIsDisplayed()
        compose.onNodeWithContentDescription("Photo 6").assertIsDisplayed()
        compose.onNodeWithContentDescription("Photo 7").assertIsDisplayed()
        compose.onNodeWithContentDescription("Fermer les photos").performClick()
        compose.onNodeWithText("7 photos").assertDoesNotExist()
    }

    private fun checkGroup(style: MapStyle, zoom: Double) {
        // Les deux photos partagent volontairement leur id numérique et leur position.
        val mine = FlowerMarker(7, home.latitude, home.longitude, thumbnailModel = R.drawable.avatar_default_bee)
        val friend = FlowerMarker(
            7, home.latitude, home.longitude, navigable = false,
            thumbnailModel = R.drawable.avatar_default_butterfly,
        )
        val markers = mutableStateOf(listOf(mine, friend))
        showMap(style, zoom) { markers.value }
        compose.waitUntil(if (live) 65000 else 10000) {
            compose.runOnUiThread {
                val ready = map.value ?: return@runOnUiThread false
                val point = ready.projection.toScreenLocation(home)
                point.y -= with(compose.density) { 32.dp.toPx() }
                ready.queryRenderedFeatures(point, MapLayers.CLUSTERS).isNotEmpty()
            }
        }
        fun tapGroup() = compose.onRoot().performTouchInput {
            click(center - Offset(0f, 32.dp.toPx()))
        }
        if (zoom < NEAR_ZOOM) {
            tapGroup()
            compose.waitUntil(8000) {
                compose.runOnUiThread { (map.value?.cameraPosition?.zoom ?: 0.0) >= NEAR_ZOOM }
            }
            compose.onNodeWithText("2 photos").assertDoesNotExist()
        }
        tapGroup()
        compose.waitUntil(10000) {
            runCatching { compose.onNodeWithText("Cendras", substring = true).fetchSemanticsNode() }.isSuccess
        }
        compose.onNodeWithText("2 photos").assertIsDisplayed()
        for (marker in listOf(friend, mine)) {
            val photo = hasContentDescription("Photo ", substring = true)
            val friendPhoto = hasContentDescription("d’un ami", substring = true)
            val node = compose.onNode(if (marker.navigable) photo and !friendPhoto else friendPhoto)
            node.performClick()
            if (opened != marker) node.performClick()
            compose.runOnIdle { assertEquals(marker, opened) }
        }
        compose.runOnIdle { markers.value = listOf(mine) }
        compose.onNodeWithText("2 photos").assertDoesNotExist()
    }

    private fun showMap(style: MapStyle, zoom: Double, markers: () -> List<FlowerMarker>) {
        compose.setContent {
            FloraPinTheme(darkTheme = style == MapStyle.DARK) {
                FlowerMap(
                    mapRef = map,
                    markers = markers(),
                    selectedStyle = style,
                    styleBuilder = {
                        if (live) Style.Builder().fromUri(mapTilerStyleUrl(BuildConfig.MAPTILER_API_KEY, style))
                        else Style.Builder().fromJson(
                            """{"version":8,"sources":{},"layers":[{"id":"base","type":"background"}]}""",
                        )
                    },
                    locationGranted = false,
                    offlineRegions = emptyList(),
                    initialCamera = CameraPosition.Builder().target(home).zoom(zoom).build(),
                    onOpen = { opened = it },
                    controls = {},
                )
            }
        }
    }
}
