package br.com.bfproducoes.cheguei.notification

import android.content.Context
import br.com.bfproducoes.cheguei.domain.model.ArrivalTrip
import br.com.bfproducoes.cheguei.domain.model.TripStatus
import br.com.bfproducoes.cheguei.domain.util.TimeFormatter

/**
 * Processa atualizações em tempo real dos trajetos recebidos (`incomingTrips`) e dispara
 * notificação local de alta prioridade sempre que um contato muda para `ARRIVED`,
 * sem repetir alertas antigos já concluídos.
 */
class RecipientArrivalMonitor(
    private val context: Context,
    private val notifiedTripsStore: NotifiedTripsStore
) {
    private var initializedForUid: String? = null

    fun onIncomingTripsSnapshot(recipientUid: String, trips: List<ArrivalTrip>) {
        val now = System.currentTimeMillis()
        val isFirstSnapshotForUser = initializedForUid != recipientUid

        if (isFirstSnapshotForUser) {
            initializedForUid = recipientUid
            val oldCompletedIds = trips
                .filter {
                    it.status == TripStatus.ARRIVED &&
                        (it.arrivedAtMillis ?: it.createdAtMillis) < (now - RECENT_ARRIVAL_WINDOW_MS)
                }
                .map { it.id }
            notifiedTripsStore.seedAlreadyCompleted(oldCompletedIds)
        }

        val freshlyArrived = trips.filter { trip ->
            trip.status == TripStatus.ARRIVED &&
                (trip.arrivedAtMillis ?: trip.createdAtMillis) >= (now - RECENT_ARRIVAL_WINDOW_MS)
        }

        for (trip in freshlyArrived) {
            if (notifiedTripsStore.tryMarkNotified(trip.id)) {
                val timeLabel = TimeFormatter.formatSmartTimestamp(
                    trip.arrivedAtMillis ?: now
                )
                NotificationHelper.showArrivalAlertNotification(
                    context = context,
                    title = "${trip.travelerName} chegou!",
                    body = "Chegada confirmada em ${trip.destinationName} $timeLabel.",
                    tripId = trip.id
                )
            }
        }
    }

    companion object {
        // Janela de 10 minutos para notificar chegadas recentes ao abrir/sincronizar o app
        private const val RECENT_ARRIVAL_WINDOW_MS = 10L * 60L * 1_000L
    }
}
