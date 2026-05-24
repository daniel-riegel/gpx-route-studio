package com.example.gpxroutestudio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView

// Default camera: Grote Markt (city hall), Antwerp.
// Replaced in step 3a when the map centers on the loaded GPX bounding box.
private val DEFAULT_LOCATION = GeoPoint(51.2213, 4.3997)
private const val DEFAULT_ZOOM = 15.0

@Composable
fun MapScreen(modifier: Modifier = Modifier) {
    OsmdroidMapView(modifier = modifier)
}

@Composable
fun OsmdroidMapView(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // MapView is created once and reused across recompositions.
    // Uses the Activity context (not applicationContext) — osmdroid requires it.
    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(DEFAULT_ZOOM)
            controller.setCenter(DEFAULT_LOCATION)
        }
    }

    // Forward Activity lifecycle events to osmdroid so it can
    // pause tile loading when backgrounded and release resources on destroy.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE  -> mapView.onPause()
                else                      -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach() // releases tile-download threads and overlays
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier
    )
}
