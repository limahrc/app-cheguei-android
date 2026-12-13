package br.com.bfproducoes.cheguei.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import br.com.bfproducoes.cheguei.ChegueiApplication
import java.util.concurrent.TimeUnit

/**
 * Garante que a confirmação de chegada (`ARRIVED`) seja sincronizada com o Firestore e com o
 * Push Worker assim que a conexão de internet voltar (ex: usuário chegou em garagem sem sinal).
 */
class PendingArrivalSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val tripId = inputData.getString(KEY_TRIP_ID)?.takeIf { it.isNotBlank() }
            ?: return Result.failure()
        val arrivedAt = inputData.getLong(KEY_ARRIVED_AT_MILLIS, System.currentTimeMillis())

        val app = applicationContext as? ChegueiApplication ?: return Result.retry()
        val syncResult = app.container.tripRepository.markTripArrived(
            tripId = tripId,
            arrivedAtMillis = arrivedAt
        )

        return if (syncResult.isSuccess) {
            Result.success()
        } else if (runAttemptCount < 5) {
            Result.retry()
        } else {
            Result.failure()
        }
    }

    companion object {
        private const val KEY_TRIP_ID = "trip_id"
        private const val KEY_ARRIVED_AT_MILLIS = "arrived_at_millis"

        fun enqueue(context: Context, tripId: String, arrivedAtMillis: Long) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<PendingArrivalSyncWorker>()
                .setConstraints(constraints)
                .setInputData(
                    workDataOf(
                        KEY_TRIP_ID to tripId,
                        KEY_ARRIVED_AT_MILLIS to arrivedAtMillis
                    )
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    15L,
                    TimeUnit.SECONDS
                )
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                "pending_arrival_sync_$tripId",
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
