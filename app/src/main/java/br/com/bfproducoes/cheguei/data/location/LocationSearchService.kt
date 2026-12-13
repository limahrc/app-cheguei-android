package br.com.bfproducoes.cheguei.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class PlaceSuggestion(
    val title: String,
    val subtitle: String,
    val lat: Double,
    val lng: Double
)

class LocationSearchService(private val context: Context) {

    private val fusedClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentCoordinates(): Pair<Double, Double>? {
        if (!hasLocationPermission()) return null
        val fresh = runCatching {
            fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null).await()
        }.getOrNull()
        if (fresh != null) {
            return fresh.latitude to fresh.longitude
        }
        val last = runCatching { fusedClient.lastLocation.await() }.getOrNull()
        return last?.let { it.latitude to it.longitude }
    }

    suspend fun searchPlaces(query: String): Result<List<PlaceSuggestion>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanQuery = query.trim()
            require(cleanQuery.length >= 3) { "Digite ao menos 3 caracteres para buscar o local." }

            val nominatimResults = runCatching { searchViaNominatim(cleanQuery) }.getOrNull()
            if (!nominatimResults.isNullOrEmpty()) {
                return@runCatching nominatimResults
            }

            searchViaAndroidGeocoder(cleanQuery)
        }
    }

    suspend fun reverseGeocodeLabel(lat: Double, lng: Double): String = withContext(Dispatchers.IO) {
        val nominatimName = runCatching {
            val urlStr =
                "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$lat&lon=$lng&zoom=18&addressdetails=1"
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 5_000
                setRequestProperty("User-Agent", "${context.packageName}/1.0 (Android)")
                setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9")
            }
            try {
                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val name = json.optString("name").takeIf { it.isNotBlank() }
                    val addr = json.optJSONObject("address")
                    val road = addr?.optString("road")?.takeIf { it.isNotBlank() }
                    val suburb = addr?.optString("suburb")?.takeIf { it.isNotBlank() }
                        ?: addr?.optString("neighbourhood")?.takeIf { it.isNotBlank() }
                    listOfNotNull(name ?: road, suburb).joinToString(" - ").takeIf { it.isNotBlank() }
                        ?: json.optString("display_name").substringBefore(",").takeIf { it.isNotBlank() }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()

        if (!nominatimName.isNullOrBlank()) {
            return@withContext nominatimName.take(120)
        }

        String.format(Locale.US, "Local (%.5f, %.5f)", lat, lng)
    }

    private fun searchViaNominatim(query: String): List<PlaceSuggestion> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val urlStr =
            "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=5&q=$encoded"
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7_000
            readTimeout = 7_000
            setRequestProperty("User-Agent", "${context.packageName}/1.0 (Android)")
            setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9")
        }

        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                error("HTTP ${conn.responseCode}")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val array = JSONArray(body)
            val list = mutableListOf<PlaceSuggestion>()
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val lat = item.optString("lat").toDoubleOrNull() ?: continue
                val lng = item.optString("lon").toDoubleOrNull() ?: continue
                val displayName = item.optString("display_name", "Local encontrado")
                val name = item.optString("name").takeIf { it.isNotBlank() }
                    ?: displayName.substringBefore(",").trim()
                list.add(
                    PlaceSuggestion(
                        title = name.take(100),
                        subtitle = displayName,
                        lat = lat,
                        lng = lng
                    )
                )
            }
            return list
        } finally {
            conn.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun searchViaAndroidGeocoder(query: String): List<PlaceSuggestion> {
        if (!Geocoder.isPresent()) return emptyList()
        val geocoder = Geocoder(context, Locale.forLanguageTag("pt-BR"))
        val addresses = geocoder.getFromLocationName(query, 5).orEmpty()
        return addresses.map { addr ->
            val line = addr.getAddressLine(0) ?: query
            val title = addr.featureName?.takeIf { it.isNotBlank() }
                ?: addr.thoroughfare?.takeIf { it.isNotBlank() }
                ?: line.substringBefore(",")
            PlaceSuggestion(
                title = title.take(100),
                subtitle = line,
                lat = addr.latitude,
                lng = addr.longitude
            )
        }
    }
}
