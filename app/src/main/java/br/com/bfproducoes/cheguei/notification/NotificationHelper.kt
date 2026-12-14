package br.com.bfproducoes.cheguei.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import br.com.bfproducoes.cheguei.MainActivity
import br.com.bfproducoes.cheguei.R
import br.com.bfproducoes.cheguei.service.ArrivalTrackingService

object NotificationHelper {
    const val CHANNEL_ARRIVAL_ALERTS = "arrival_alerts_high"
    const val CHANNEL_TRACKING = "tracking_foreground_low"
    const val TRACKING_NOTIFICATION_ID = 1001

    fun createNotificationChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val arrivalChannel = NotificationChannel(
            CHANNEL_ARRIVAL_ALERTS,
            context.getString(R.string.channel_arrival_alerts_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_arrival_alerts_desc)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 400L, 200L, 400L)
        }

        val trackingChannel = NotificationChannel(
            CHANNEL_TRACKING,
            context.getString(R.string.channel_tracking_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_tracking_desc)
            setShowBadge(false)
        }

        manager.createNotificationChannels(listOf(arrivalChannel, trackingChannel))
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun showArrivalAlertNotification(
        context: Context,
        title: String,
        body: String,
        tripId: String? = null
    ) {
        if (!hasNotificationPermission(context)) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (tripId != null) {
                putExtra("tripId", tripId)
            }
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            tripId?.hashCode() ?: 0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ARRIVAL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_cheguei)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val notificationId = tripId?.hashCode() ?: (System.currentTimeMillis() and 0x7FFFFFFF).toInt()
        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }

    fun buildTrackingNotification(
        context: Context,
        destinationName: String,
        distanceText: String? = null,
        tripId: String? = null,
        isGpsDisabledWarning: Boolean = false
    ): Notification {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            TRACKING_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val titleText = if (isGpsDisabledWarning) {
            "Atenção: GPS desligado"
        } else {
            "Monitorando chegada"
        }

        val contentText = when {
            isGpsDisabledWarning -> "Ative a localização do aparelho para detectar chegada em $destinationName"
            !distanceText.isNullOrBlank() -> "A $distanceText de $destinationName"
            else -> "Monitorando trajeto até $destinationName"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_stat_cheguei)
            .setContentTitle(titleText)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openPendingIntent)

        if (!tripId.isNullOrBlank()) {
            val confirmIntent = Intent(context, ArrivalTrackingService::class.java).apply {
                action = ArrivalTrackingService.ACTION_CONFIRM_ARRIVAL_NOW
                putExtra(ArrivalTrackingService.EXTRA_TRIP_ID, tripId)
                putExtra(ArrivalTrackingService.EXTRA_DESTINATION_NAME, destinationName)
            }
            val confirmPending = PendingIntent.getService(
                context,
                TRACKING_NOTIFICATION_ID + 1,
                confirmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val cancelIntent = Intent(context, ArrivalTrackingService::class.java).apply {
                action = ArrivalTrackingService.ACTION_CANCEL_TRIP
                putExtra(ArrivalTrackingService.EXTRA_TRIP_ID, tripId)
            }
            val cancelPending = PendingIntent.getService(
                context,
                TRACKING_NOTIFICATION_ID + 2,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            builder.addAction(0, "Já cheguei", confirmPending)
            builder.addAction(0, "Cancelar", cancelPending)
        }

        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun updateTrackingNotification(
        context: Context,
        destinationName: String,
        distanceText: String?,
        tripId: String?,
        isGpsDisabledWarning: Boolean = false
    ) {
        if (!hasNotificationPermission(context)) return
        val notification = buildTrackingNotification(
            context = context,
            destinationName = destinationName,
            distanceText = distanceText,
            tripId = tripId,
            isGpsDisabledWarning = isGpsDisabledWarning
        )
        NotificationManagerCompat.from(context).notify(TRACKING_NOTIFICATION_ID, notification)
    }
}
