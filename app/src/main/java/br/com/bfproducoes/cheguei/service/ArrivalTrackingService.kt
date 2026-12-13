package br.com.bfproducoes.cheguei.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import br.com.bfproducoes.cheguei.ChegueiApplication
import br.com.bfproducoes.cheguei.data.location.ArrivalDetectionEvaluator
import br.com.bfproducoes.cheguei.data.location.LiveTrackingSnapshot
import br.com.bfproducoes.cheguei.domain.model.ArrivalTrip
import br.com.bfproducoes.cheguei.notification.NotificationHelper
import br.com.bfproducoes.cheguei.worker.PendingArrivalSyncWorker
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class ArrivalTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var geofencingClient: GeofencingClient

    private var activeTripId: String? = null
    private var activeDestinationName: String = "destino"
    private var evaluator: ArrivalDetectionEvaluator? = null
    private val arrivalCommitLock = AtomicBoolean(false)
    private var lastNotificationUpdateMillis: Long = 0L
    private var isLocationCallbackRegistered: Boolean = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            if (!hasLocationPermission()) {
                stopTrackingAndService()
                return
            }
            val location = result.lastLocation ?: return
            handleLocationReading(location)
        }

        override fun onLocationAvailability(availability: LocationAvailability) {
            val app = application as? ChegueiApplication
            val gpsEnabled = app?.container?.locationProviderMonitor?.isLocationEnabled() ?: true
            if (!gpsEnabled || !availability.isLocationAvailable) {
                NotificationHelper.updateTrackingNotification(
                    context = this@ArrivalTrackingService,
                    destinationName = activeDestinationName,
                    distanceText = null,
                    tripId = activeTripId,
                    isGpsDisabledWarning = !gpsEnabled
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        geofencingClient = LocationServices.getGeofencingClient(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTrackingAndService()
                return START_NOT_STICKY
            }

            ACTION_CONFIRM_ARRIVAL_NOW -> {
                val tripId = intent.getStringExtra(EXTRA_TRIP_ID) ?: activeTripId
                val destName = intent.getStringExtra(EXTRA_DESTINATION_NAME) ?: activeDestinationName
                if (!tripId.isNullOrBlank()) {
                    commitArrivalOnce(tripId, destName)
                } else {
                    stopTrackingAndService()
                }
                return START_NOT_STICKY
            }

            ACTION_CANCEL_TRIP -> {
                val tripId = intent.getStringExtra(EXTRA_TRIP_ID) ?: activeTripId
                cancelTripAndStop(tripId)
                return START_NOT_STICKY
            }

            ACTION_GEOFENCE_TRIGGERED -> {
                val tripId = intent.getStringExtra(EXTRA_TRIP_ID)
                if (activeTripId != null && (tripId == null || tripId == activeTripId)) {
                    val lat = intent.getDoubleExtra(EXTRA_TRIGGER_LAT, Double.NaN)
                    val lng = intent.getDoubleExtra(EXTRA_TRIGGER_LNG, Double.NaN)
                    val acc = if (intent.hasExtra(EXTRA_TRIGGER_ACCURACY)) {
                        intent.getFloatExtra(EXTRA_TRIGGER_ACCURACY, 20f)
                    } else {
                        null
                    }
                    if (!lat.isNaN() && !lng.isNaN()) {
                        processCoordinates(lat, lng, acc)
                    }
                }
                return START_STICKY
            }

            else -> {
                if (!hasLocationPermission()) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                val tripId = intent?.getStringExtra(EXTRA_TRIP_ID)
                if (tripId.isNullOrBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                val destinationName = intent.getStringExtra(EXTRA_DESTINATION_NAME) ?: "destino"
                val destLat = intent.getDoubleExtra(EXTRA_DEST_LAT, 0.0)
                val destLng = intent.getDoubleExtra(EXTRA_DEST_LNG, 0.0)
                val radiusMeters = intent.getFloatExtra(EXTRA_RADIUS_METERS, 120f)

                startNewTrackingSession(
                    tripId = tripId,
                    destinationName = destinationName,
                    destLat = destLat,
                    destLng = destLng,
                    radiusMeters = radiusMeters
                )
            }
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startNewTrackingSession(
        tripId: String,
        destinationName: String,
        destLat: Double,
        destLng: Double,
        radiusMeters: Float
    ) {
        cleanupLocationListeners()

        activeTripId = tripId
        activeDestinationName = destinationName
        arrivalCommitLock.set(false)
        lastNotificationUpdateMillis = 0L
        evaluator = ArrivalDetectionEvaluator(
            targetLat = destLat,
            targetLng = destLng,
            radiusMeters = radiusMeters
        )

        val initialNotification = NotificationHelper.buildTrackingNotification(
            context = this,
            destinationName = destinationName,
            distanceText = null,
            tripId = tripId
        )
        ServiceCompat.startForeground(
            this,
            NotificationHelper.TRACKING_NOTIFICATION_ID,
            initialNotification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        )

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 4_000L)
            .setMinUpdateIntervalMillis(2_000L)
            .setMinUpdateDistanceMeters(3f)
            .setWaitForAccurateLocation(false)
            .build()

        fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        isLocationCallbackRegistered = true

        registerBackupGeofence(tripId, destLat, destLng, radiusMeters)

        // Leitura imediata para já calcular distância inicial (ou confirmar caso já esteja no local)
        fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { loc ->
                if (loc != null && activeTripId == tripId) {
                    handleLocationReading(loc)
                }
            }
    }

    @SuppressLint("MissingPermission")
    private fun registerBackupGeofence(
        tripId: String,
        lat: Double,
        lng: Double,
        radiusMeters: Float
    ) {
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val geofence = Geofence.Builder()
            .setRequestId(tripId)
            .setCircularRegion(lat, lng, radiusMeters.coerceAtLeast(50f))
            .setExpirationDuration(MAX_GEOFENCE_DURATION_MS)
            .setLoiteringDelay(5_000)
            .setTransitionTypes(
                Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_DWELL
            )
            .build()

        val geofencingRequest = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofence(geofence)
            .build()

        runCatching {
            geofencingClient.addGeofences(geofencingRequest, geofencePendingIntent())
        }
    }

    private fun geofencePendingIntent(): PendingIntent {
        val intent = Intent(this, GeofenceBroadcastReceiver::class.java)
        return PendingIntent.getBroadcast(
            this,
            GEOFENCE_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
    }

    private fun handleLocationReading(location: Location) {
        val accuracy = if (location.hasAccuracy()) location.accuracy else null
        processCoordinates(location.latitude, location.longitude, accuracy)
    }

    private fun processCoordinates(lat: Double, lng: Double, accuracyMeters: Float?) {
        val currentTripId = activeTripId ?: return
        val currentEvaluator = evaluator ?: return
        val app = application as? ChegueiApplication ?: return

        val evaluation = currentEvaluator.evaluateReading(
            lat = lat,
            lng = lng,
            accuracyMeters = accuracyMeters
        )

        app.container.trackingStateHolder.update(
            LiveTrackingSnapshot(
                tripId = currentTripId,
                destinationName = activeDestinationName,
                currentLat = lat,
                currentLng = lng,
                distanceMeters = evaluation.distanceMeters,
                accuracyMeters = accuracyMeters,
                consecutiveInsideHits = evaluation.consecutiveHits
            )
        )

        if (evaluation.shouldTriggerArrival) {
            commitArrivalOnce(currentTripId, activeDestinationName)
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastNotificationUpdateMillis >= 4_000L) {
            lastNotificationUpdateMillis = now
            val distanceLabel = ArrivalDetectionEvaluator.formatDistance(evaluation.distanceMeters)
            NotificationHelper.updateTrackingNotification(
                context = this,
                destinationName = activeDestinationName,
                distanceText = distanceLabel,
                tripId = currentTripId
            )
        }
    }

    private fun commitArrivalOnce(tripId: String, destinationName: String) {
        if (!arrivalCommitLock.compareAndSet(false, true)) return

        val arrivedAtMillis = System.currentTimeMillis()
        cleanupLocationListeners()
        val app = application as? ChegueiApplication

        serviceScope.launch {
            var syncedImmediately = false
            if (app != null) {
                var attempt = 0
                while (attempt < 3 && !syncedImmediately) {
                    val result = app.container.tripRepository.markTripArrived(
                        tripId = tripId,
                        arrivedAtMillis = arrivedAtMillis
                    )
                    if (result.isSuccess) {
                        syncedImmediately = true
                    } else {
                        attempt += 1
                        if (attempt < 3) delay(1_500L * attempt)
                    }
                }
                if (!syncedImmediately) {
                    PendingArrivalSyncWorker.enqueue(
                        context = this@ArrivalTrackingService,
                        tripId = tripId,
                        arrivedAtMillis = arrivedAtMillis
                    )
                }
                app.container.trackingStateHolder.clear(tripId)
            }

            val bodyMessage = if (syncedImmediately) {
                "Chegada registrada. Seus contatos selecionados estão sendo notificados."
            } else {
                "Chegada registrada offline! Assim que a conexão voltar, seus contatos serão avisados automaticamente."
            }

            NotificationHelper.showArrivalAlertNotification(
                context = this@ArrivalTrackingService,
                title = "Você chegou em $destinationName!",
                body = bodyMessage,
                tripId = tripId
            )

            activeTripId = null
            evaluator = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun cancelTripAndStop(tripId: String?) {
        cleanupLocationListeners()
        val app = application as? ChegueiApplication
        serviceScope.launch {
            if (app != null && !tripId.isNullOrBlank()) {
                app.container.tripRepository.cancelTrip(tripId)
                app.container.trackingStateHolder.clear(tripId)
            } else {
                app?.container?.trackingStateHolder?.clear()
            }
            activeTripId = null
            evaluator = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopTrackingAndService() {
        val currentId = activeTripId
        cleanupLocationListeners()
        (application as? ChegueiApplication)?.container?.trackingStateHolder?.clear(currentId)
        activeTripId = null
        evaluator = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupLocationListeners() {
        if (isLocationCallbackRegistered) {
            runCatching { fusedClient.removeLocationUpdates(locationCallback) }
            isLocationCallbackRegistered = false
        }
        runCatching { geofencingClient.removeGeofences(geofencePendingIntent()) }
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onDestroy() {
        cleanupLocationListeners()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "br.com.bfproducoes.cheguei.action.START_TRACKING"
        const val ACTION_STOP = "br.com.bfproducoes.cheguei.action.STOP_TRACKING"
        const val ACTION_CONFIRM_ARRIVAL_NOW = "br.com.bfproducoes.cheguei.action.CONFIRM_ARRIVAL_NOW"
        const val ACTION_CANCEL_TRIP = "br.com.bfproducoes.cheguei.action.CANCEL_TRIP"
        const val ACTION_GEOFENCE_TRIGGERED = "br.com.bfproducoes.cheguei.action.GEOFENCE_TRIGGERED"

        const val EXTRA_DESTINATION_NAME = "extra_destination_name"
        const val EXTRA_TRIP_ID = "extra_trip_id"
        const val EXTRA_DEST_LAT = "extra_dest_lat"
        const val EXTRA_DEST_LNG = "extra_dest_lng"
        const val EXTRA_RADIUS_METERS = "extra_radius_meters"
        const val EXTRA_TRIGGER_LAT = "extra_trigger_lat"
        const val EXTRA_TRIGGER_LNG = "extra_trigger_lng"
        const val EXTRA_TRIGGER_ACCURACY = "extra_trigger_accuracy"

        private const val GEOFENCE_REQUEST_CODE = 2001
        private const val MAX_GEOFENCE_DURATION_MS = 12L * 60L * 60L * 1000L // 12 horas

        fun start(context: Context, trip: ArrivalTrip) {
            val intent = Intent(context, ArrivalTrackingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TRIP_ID, trip.id)
                putExtra(EXTRA_DESTINATION_NAME, trip.destinationName)
                putExtra(EXTRA_DEST_LAT, trip.destinationLat)
                putExtra(EXTRA_DEST_LNG, trip.destinationLng)
                putExtra(EXTRA_RADIUS_METERS, trip.radiusMeters)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ArrivalTrackingService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun confirmArrivalNow(context: Context, trip: ArrivalTrip) {
            val intent = Intent(context, ArrivalTrackingService::class.java).apply {
                action = ACTION_CONFIRM_ARRIVAL_NOW
                putExtra(EXTRA_TRIP_ID, trip.id)
                putExtra(EXTRA_DESTINATION_NAME, trip.destinationName)
            }
            context.startService(intent)
        }
    }
}
