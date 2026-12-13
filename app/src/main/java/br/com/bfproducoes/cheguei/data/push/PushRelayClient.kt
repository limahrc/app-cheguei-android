package br.com.bfproducoes.cheguei.data.push

import br.com.bfproducoes.cheguei.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cliente opcional para acionar um Worker gratuito (ex: Cloudflare Workers) que envia
 * o Push FCM HTTP v1 quando o projeto Firebase opera no plano gratuito Spark (sem Cloud Functions).
 */
class PushRelayClient(private val isFirebaseConfigured: Boolean) {

    val isWorkerConfigured: Boolean
        get() = BuildConfig.PUSH_WORKER_URL.isNotBlank()

    suspend fun triggerArrivalPush(tripId: String) {
        val endpoint = BuildConfig.PUSH_WORKER_URL.trim()
        if (!isFirebaseConfigured || endpoint.isBlank() || tripId.isBlank()) return

        val idToken = runCatching {
            FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
        }.getOrNull() ?: return

        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("${endpoint.trimEnd('/')}/notify-arrival")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("Authorization", "Bearer $idToken")
                }
                try {
                    val payload = JSONObject().put("tripId", tripId).toString()
                    conn.outputStream.bufferedWriter().use { it.write(payload) }
                    conn.responseCode
                } finally {
                    conn.disconnect()
                }
            }
        }
    }
}
