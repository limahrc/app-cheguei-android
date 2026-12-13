package br.com.bfproducoes.cheguei.service

import br.com.bfproducoes.cheguei.ChegueiApplication
import br.com.bfproducoes.cheguei.notification.NotificationHelper
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ChegueiMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = application as? ChegueiApplication ?: return
        serviceScope.launch {
            app.container.authRepository.syncFcmToken(token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val app = application as? ChegueiApplication
        val travelerName = message.data["travelerName"]
        val destinationName = message.data["destinationName"]
        val tripId = message.data["tripId"]

        if (!tripId.isNullOrBlank() && app != null) {
            val shouldNotify = app.container.notifiedTripsStore.tryMarkNotified(tripId)
            if (!shouldNotify) return
        }

        val title = message.notification?.title
            ?: if (!travelerName.isNullOrBlank()) "$travelerName chegou!" else "Cheguei!"
        val body = message.notification?.body
            ?: if (!destinationName.isNullOrBlank()) {
                "Chegada confirmada em $destinationName."
            } else {
                "Seu contato chegou ao local designado."
            }

        NotificationHelper.showArrivalAlertNotification(
            context = this,
            title = title,
            body = body,
            tripId = tripId
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
