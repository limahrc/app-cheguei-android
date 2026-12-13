package br.com.bfproducoes.cheguei

import br.com.bfproducoes.cheguei.data.location.ArrivalDetectionEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrivalDetectionEvaluatorTest {

    private val targetLat = -20.31550
    private val targetLng = -40.31280

    @Test
    fun `reading far outside radius does not trigger arrival`() {
        val evaluator = ArrivalDetectionEvaluator(
            targetLat = targetLat,
            targetLng = targetLng,
            radiusMeters = 120f
        )

        // ~1.1 km ao norte
        val res = evaluator.evaluateReading(
            lat = -20.30550,
            lng = targetLng,
            accuracyMeters = 10f
        )

        assertFalse(res.isInsideRadius)
        assertFalse(res.shouldTriggerArrival)
        assertEquals(0, res.consecutiveHits)
    }

    @Test
    fun `noisy coarse GPS jump inside radius is rejected as false positive`() {
        val evaluator = ArrivalDetectionEvaluator(
            targetLat = targetLat,
            targetLng = targetLng,
            radiusMeters = 100f
        )

        // Coordenada exatamente no alvo, mas com imprecisão grosseira de 400m (torre celular)
        val res = evaluator.evaluateReading(
            lat = targetLat,
            lng = targetLng,
            accuracyMeters = 400f
        )

        assertFalse(res.isReliableAccuracy)
        assertFalse(res.isInsideRadius)
        assertFalse(res.shouldTriggerArrival)
    }

    @Test
    fun `high accuracy reading well inside radius triggers once and stays idempotent`() {
        val evaluator = ArrivalDetectionEvaluator(
            targetLat = targetLat,
            targetLng = targetLng,
            radiusMeters = 120f
        )

        val first = evaluator.evaluateReading(
            lat = targetLat,
            lng = targetLng,
            accuracyMeters = 12f
        )
        assertTrue(first.shouldTriggerArrival)
        assertTrue(evaluator.hasTriggeredArrival)

        val duplicate = evaluator.evaluateReading(
            lat = targetLat,
            lng = targetLng,
            accuracyMeters = 8f
        )
        assertFalse(duplicate.shouldTriggerArrival)
    }

    @Test
    fun `moderate accuracy requires two consecutive readings and resets if user leaves`() {
        val evaluator = ArrivalDetectionEvaluator(
            targetLat = targetLat,
            targetLng = targetLng,
            radiusMeters = 120f
        )

        // 1ª leitura com precisão moderada (45m > 25m): ainda não dispara
        val hit1 = evaluator.evaluateReading(
            lat = targetLat,
            lng = targetLng,
            accuracyMeters = 45f
        )
        assertTrue(hit1.isInsideRadius)
        assertFalse(hit1.shouldTriggerArrival)
        assertEquals(1, hit1.consecutiveHits)

        // Leitura fora do raio reseta contador
        val outside = evaluator.evaluateReading(
            lat = -20.31000,
            lng = targetLng,
            accuracyMeters = 20f
        )
        assertFalse(outside.shouldTriggerArrival)
        assertEquals(0, outside.consecutiveHits)

        // Duas leituras consecutivas dentro do raio confirmam chegada
        val again1 = evaluator.evaluateReading(targetLat, targetLng, 45f)
        assertFalse(again1.shouldTriggerArrival)
        val again2 = evaluator.evaluateReading(targetLat, targetLng, 45f)
        assertTrue(again2.shouldTriggerArrival)
    }
}
