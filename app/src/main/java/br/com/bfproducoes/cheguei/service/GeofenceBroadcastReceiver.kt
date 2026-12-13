package br.com.bfproducoes.cheguei.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent

class GeofenceBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) return

        val transition = event.geofenceTransition
        if (transition == Geofence.GEOFENCE_TRANSITION_ENTER ||
            transition == Geofence.GEOFENCE_TRANSITION_DWELL
        ) {
            val location = event.triggeringLocation ?: return
            val tripId = event.triggeringGeofences?.firstOrNull()?.requestId

            val serviceIntent = Intent(context, ArrivalTrackingService::class.java).apply {
                action = ArrivalTrackingService.ACTION_GEOFENCE_TRIGGERED
                if (tripId != null) {
                    putExtra(ArrivalTrackingService.EXTRA_TRIP_ID, tripId)
                }
                putExtra(ArrivalTrackingService.EXTRA_TRIGGER_LAT, location.latitude)
                putExtra(ArrivalTrackingService.EXTRA_TRIGGER_LNG, location.longitude)
                if (location.hasAccuracy()) {
                    putExtra(ArrivalTrackingService.EXTRA_TRIGGER_ACCURACY, location.accuracy)
                }
            }
            runCatching { context.startService(serviceIntent) }
        }
    }
}
