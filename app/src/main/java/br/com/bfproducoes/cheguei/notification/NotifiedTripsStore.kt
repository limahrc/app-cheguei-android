package br.com.bfproducoes.cheguei.notification

import android.content.Context

/**
 * Garante que cada `tripId` dispare no máximo 1 notificação sonora de chegada no aparelho
 * do destinatário, evitando duplicidade entre o Push FCM e o listener em tempo real do Firestore.
 */
class NotifiedTripsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun tryMarkNotified(tripId: String): Boolean {
        if (tripId.isBlank()) return true
        val current = prefs.getStringSet(KEY_TRIP_IDS, emptySet()).orEmpty()
        if (tripId in current) return false

        val updated = (current + tripId).toList().takeLast(MAX_STORED_IDS).toSet()
        prefs.edit().putStringSet(KEY_TRIP_IDS, updated).apply()
        return true
    }

    @Synchronized
    fun seedAlreadyCompleted(tripIds: Collection<String>) {
        if (tripIds.isEmpty()) return
        val current = prefs.getStringSet(KEY_TRIP_IDS, emptySet()).orEmpty()
        val updated = (current + tripIds.filter { it.isNotBlank() })
            .toList()
            .takeLast(MAX_STORED_IDS)
            .toSet()
        prefs.edit().putStringSet(KEY_TRIP_IDS, updated).apply()
    }

    companion object {
        private const val PREFS_NAME = "cheguei_notified_trips"
        private const val KEY_TRIP_IDS = "notified_trip_ids"
        private const val MAX_STORED_IDS = 200
    }
}
