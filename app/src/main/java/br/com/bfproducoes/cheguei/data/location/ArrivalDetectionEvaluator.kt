package br.com.bfproducoes.cheguei.data.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class LiveTrackingSnapshot(
    val tripId: String,
    val destinationName: String,
    val currentLat: Double,
    val currentLng: Double,
    val distanceMeters: Float,
    val accuracyMeters: Float?,
    val consecutiveInsideHits: Int,
    val lastUpdatedMillis: Long = System.currentTimeMillis()
)

class TrackingStateHolder {
    private val _snapshot = MutableStateFlow<LiveTrackingSnapshot?>(null)
    val snapshot: StateFlow<LiveTrackingSnapshot?> = _snapshot.asStateFlow()

    fun update(newSnapshot: LiveTrackingSnapshot) {
        _snapshot.value = newSnapshot
    }

    fun clear(tripId: String? = null) {
        val current = _snapshot.value
        if (tripId == null || current?.tripId == tripId) {
            _snapshot.value = null
        }
    }
}

/**
 * Avaliador puro (testável em JVM sem depender do framework Android) para validar
 * se uma leitura GPS realmente representa chegada válida dentro do raio designado,
 * filtrando saltos grosseiros de rede/torre celular e exigindo confirmação consistente.
 */
class ArrivalDetectionEvaluator(
    private val targetLat: Double,
    private val targetLng: Double,
    private val radiusMeters: Float,
    private val requiredConsecutiveHits: Int = 2
) {
    var consecutiveInsideHits: Int = 0
        private set

    var hasTriggeredArrival: Boolean = false
        private set

    data class EvaluationResult(
        val distanceMeters: Float,
        val isReliableAccuracy: Boolean,
        val isInsideRadius: Boolean,
        val shouldTriggerArrival: Boolean,
        val consecutiveHits: Int
    )

    fun evaluateReading(
        lat: Double,
        lng: Double,
        accuracyMeters: Float?
    ): EvaluationResult {
        val distance = haversineMeters(lat, lng, targetLat, targetLng)

        // Descarta leituras com imprecisão maior que max(1.5x raio, 100m) para evitar falso-positivo
        val maxAcceptableAccuracy = max(radiusMeters * 1.5f, 100f)
        val reliable = accuracyMeters == null || (accuracyMeters > 0f && accuracyMeters <= maxAcceptableAccuracy)
        val inside = reliable && distance <= radiusMeters

        if (hasTriggeredArrival) {
            return EvaluationResult(
                distanceMeters = distance,
                isReliableAccuracy = reliable,
                isInsideRadius = inside,
                shouldTriggerArrival = false,
                consecutiveHits = consecutiveInsideHits
            )
        }

        if (inside) {
            consecutiveInsideHits += 1
            // Se o sinal GPS estiver muito preciso (<= 25m) e bem dentro da borda do raio,
            // confirma imediatamente; caso contrário aguarda 2 leituras consecutivas dentro do raio.
            val highConfidenceImmediate = accuracyMeters != null &&
                accuracyMeters <= 25f &&
                (distance + accuracyMeters * 0.35f) <= radiusMeters

            if (highConfidenceImmediate || consecutiveInsideHits >= requiredConsecutiveHits) {
                hasTriggeredArrival = true
                return EvaluationResult(
                    distanceMeters = distance,
                    isReliableAccuracy = true,
                    isInsideRadius = true,
                    shouldTriggerArrival = true,
                    consecutiveHits = consecutiveInsideHits
                )
            }
        } else if (reliable) {
            // Saiu efetivamente do raio com leitura confiável: zera contador consecutivo
            consecutiveInsideHits = 0
        }

        return EvaluationResult(
            distanceMeters = distance,
            isReliableAccuracy = reliable,
            isInsideRadius = inside,
            shouldTriggerArrival = false,
            consecutiveHits = consecutiveInsideHits
        )
    }

    companion object {
        private const val EARTH_RADIUS_METERS = 6_371_000.0

        fun haversineMeters(
            lat1: Double,
            lng1: Double,
            lat2: Double,
            lng2: Double
        ): Float {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val radLat1 = Math.toRadians(lat1)
            val radLat2 = Math.toRadians(lat2)

            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(radLat1) * cos(radLat2) * sin(dLng / 2) * sin(dLng / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return (EARTH_RADIUS_METERS * c).toFloat()
        }

        fun formatDistance(distanceMeters: Float): String {
            return if (distanceMeters >= 1000f) {
                val km = distanceMeters / 1000f
                String.format(java.util.Locale.forLanguageTag("pt-BR"), "%.1f km", km)
            } else {
                "${distanceMeters.roundToInt()} m"
            }
        }
    }
}
