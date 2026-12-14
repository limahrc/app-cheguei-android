package br.com.bfproducoes.cheguei.domain.model

enum class TripStatus {
    EN_ROUTE,
    ARRIVED,
    CANCELLED
}

data class UserProfile(
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val emailLowercase: String = "",
    val fcmToken: String = "",
    val updatedAtMillis: Long = 0L
)

data class Contact(
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val addedAtMillis: Long = 0L
)

data class ArrivalTrip(
    val id: String = "",
    val travelerUid: String = "",
    val travelerName: String = "",
    val recipientUids: List<String> = emptyList(),
    val destinationName: String = "",
    val destinationLat: Double = 0.0,
    val destinationLng: Double = 0.0,
    val radiusMeters: Float = 120f,
    val status: TripStatus = TripStatus.EN_ROUTE,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val arrivedAtMillis: Long? = null
)

data class SavedDestination(
    val id: String = "",
    val name: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val radiusMeters: Float = 120f,
    val defaultRecipientUids: List<String> = emptyList(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)
