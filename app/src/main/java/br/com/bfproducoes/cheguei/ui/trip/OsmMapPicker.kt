package br.com.bfproducoes.cheguei.ui.trip

import android.annotation.SuppressLint
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon

@SuppressLint("ClickableViewAccessibility")
@Composable
fun OsmMapPicker(
    selectedLat: Double,
    selectedLng: Double,
    radiusMeters: Float,
    cameraRecenterKey: Int,
    destinationTitle: String,
    onPointSelected: (Double, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnPointSelected by rememberUpdatedState(onPointSelected)
    var lastAppliedCameraKey by remember { mutableIntStateOf(-1) }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            controller.setZoom(16.5)
            controller.setCenter(GeoPoint(selectedLat, selectedLng))

            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }
        }
    }

    val radiusPolygon = remember(mapView) {
        Polygon(mapView).apply {
            fillPaint.color = 0x2E1565C0
            outlinePaint.color = 0xFF1565C0.toInt()
            outlinePaint.strokeWidth = 4f
        }
    }

    val destinationMarker = remember(mapView) {
        Marker(mapView).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }
    }

    val tapOverlay = remember(mapView) {
        MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                if (p != null) {
                    currentOnPointSelected(p.latitude, p.longitude)
                    return true
                }
                return false
            }

            override fun longPressHelper(p: GeoPoint?): Boolean {
                if (p != null) {
                    currentOnPointSelected(p.latitude, p.longitude)
                    return true
                }
                return false
            }
        })
    }

    LaunchedEffect(mapView) {
        mapView.overlays.clear()
        mapView.overlays.add(tapOverlay)
        mapView.overlays.add(radiusPolygon)
        mapView.overlays.add(destinationMarker)
        mapView.invalidate()
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            val point = GeoPoint(selectedLat, selectedLng)
            destinationMarker.position = point
            destinationMarker.title = destinationTitle.ifBlank { "Local designado" }

            radiusPolygon.points = Polygon.pointsAsCircle(point, radiusMeters.toDouble())

            if (cameraRecenterKey != lastAppliedCameraKey) {
                lastAppliedCameraKey = cameraRecenterKey
                if (view.zoomLevelDouble < 15.0) {
                    view.controller.setZoom(16.5)
                }
                view.controller.animateTo(point)
            }
            view.invalidate()
        }
    )
}
