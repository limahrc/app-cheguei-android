package br.com.bfproducoes.cheguei.data.repository

import android.content.Context
import br.com.bfproducoes.cheguei.data.location.ArrivalDetectionEvaluator
import br.com.bfproducoes.cheguei.data.push.PushRelayClient
import br.com.bfproducoes.cheguei.domain.model.ArrivalTrip
import br.com.bfproducoes.cheguei.domain.model.Contact
import br.com.bfproducoes.cheguei.domain.model.SavedDestination
import br.com.bfproducoes.cheguei.domain.model.TripStatus
import br.com.bfproducoes.cheguei.domain.model.UserProfile
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID

class FirebaseConnectionStatus(context: Context) {
    val isFirebaseConfigured: Boolean = FirebaseApp.getApps(context).isNotEmpty()
}

class AuthRepository(
    private val connectionStatus: FirebaseConnectionStatus
) {
    private val auth: FirebaseAuth?
        get() = if (connectionStatus.isFirebaseConfigured) FirebaseAuth.getInstance() else null

    private val firestore: FirebaseFirestore?
        get() = if (connectionStatus.isFirebaseConfigured) FirebaseFirestore.getInstance() else null

    // Estado local usado automaticamente enquanto google-services.json ainda não foi adicionado
    private val localUserFlow = MutableStateFlow<UserProfile?>(null)

    val currentUserUid: String?
        get() = if (connectionStatus.isFirebaseConfigured) {
            auth?.currentUser?.uid
        } else {
            localUserFlow.value?.uid
        }

    fun observeCurrentUser(): Flow<UserProfile?> {
        if (!connectionStatus.isFirebaseConfigured) {
            return localUserFlow.asStateFlow()
        }
        return callbackFlow {
            val firebaseAuth = FirebaseAuth.getInstance()
            val listener = FirebaseAuth.AuthStateListener { fa ->
                val user = fa.currentUser
                if (user == null) {
                    trySend(null)
                } else {
                    val email = user.email.orEmpty()
                    trySend(
                        UserProfile(
                            uid = user.uid,
                            displayName = user.displayName?.takeIf { it.isNotBlank() }
                                ?: email.substringBefore('@'),
                            email = email,
                            emailLowercase = email.lowercase()
                        )
                    )
                }
            }
            firebaseAuth.addAuthStateListener(listener)
            awaitClose { firebaseAuth.removeAuthStateListener(listener) }
        }
    }

    suspend fun signIn(email: String, password: String): Result<UserProfile> = runCatching {
        val cleanEmail = email.trim()
        require(cleanEmail.contains("@")) { "Informe um e-mail válido." }
        require(password.length >= 6) { "A senha deve ter pelo menos 6 caracteres." }

        if (!connectionStatus.isFirebaseConfigured) {
            val profile = UserProfile(
                uid = "local-${cleanEmail.lowercase().hashCode()}",
                displayName = cleanEmail.substringBefore('@').replaceFirstChar { it.uppercase() },
                email = cleanEmail,
                emailLowercase = cleanEmail.lowercase(),
                updatedAtMillis = System.currentTimeMillis()
            )
            localUserFlow.value = profile
            return@runCatching profile
        }

        val authResult = auth!!.signInWithEmailAndPassword(cleanEmail, password).await()
        val firebaseUser = authResult.user ?: error("Falha ao obter usuário autenticado.")

        val doc = firestore!!.collection("users").document(firebaseUser.uid).get().await()
        val storedName = doc.getString("displayName")
            ?.takeIf { it.isNotBlank() }
            ?: firebaseUser.displayName
            ?.takeIf { it.isNotBlank() }
            ?: cleanEmail.substringBefore('@')

        val profile = UserProfile(
            uid = firebaseUser.uid,
            displayName = storedName,
            email = cleanEmail,
            emailLowercase = cleanEmail.lowercase(),
            updatedAtMillis = System.currentTimeMillis()
        )
        saveUserProfile(profile)
        syncFcmToken()
        profile
    }

    suspend fun signUp(
        displayName: String,
        email: String,
        password: String
    ): Result<UserProfile> = runCatching {
        val cleanName = displayName.trim()
        val cleanEmail = email.trim()
        require(cleanName.length >= 2) { "Informe seu nome (mínimo 2 caracteres)." }
        require(cleanEmail.contains("@")) { "Informe um e-mail válido." }
        require(password.length >= 6) { "A senha deve ter pelo menos 6 caracteres." }

        if (!connectionStatus.isFirebaseConfigured) {
            val profile = UserProfile(
                uid = "local-${cleanEmail.lowercase().hashCode()}",
                displayName = cleanName,
                email = cleanEmail,
                emailLowercase = cleanEmail.lowercase(),
                updatedAtMillis = System.currentTimeMillis()
            )
            localUserFlow.value = profile
            return@runCatching profile
        }

        val authResult = auth!!.createUserWithEmailAndPassword(cleanEmail, password).await()
        val firebaseUser = authResult.user ?: error("Não foi possível criar a conta.")

        val profileUpdates = UserProfileChangeRequest.Builder()
            .setDisplayName(cleanName)
            .build()
        firebaseUser.updateProfile(profileUpdates).await()

        val fcmToken = runCatching { FirebaseMessaging.getInstance().token.await() }
            .getOrDefault("")

        val profile = UserProfile(
            uid = firebaseUser.uid,
            displayName = cleanName,
            email = cleanEmail,
            emailLowercase = cleanEmail.lowercase(),
            fcmToken = fcmToken,
            updatedAtMillis = System.currentTimeMillis()
        )
        saveUserProfile(profile)
        profile
    }

    fun signOut() {
        if (connectionStatus.isFirebaseConfigured) {
            auth?.signOut()
        } else {
            localUserFlow.value = null
        }
    }

    suspend fun syncFcmToken(explicitToken: String? = null) {
        if (!connectionStatus.isFirebaseConfigured) return
        val uid = currentUserUid ?: return
        val token = explicitToken ?: runCatching {
            FirebaseMessaging.getInstance().token.await()
        }.getOrNull() ?: return

        val payload = mapOf(
            "fcmToken" to token,
            "updatedAtMillis" to System.currentTimeMillis()
        )
        firestore?.collection("users")?.document(uid)
            ?.set(payload, SetOptions.merge())
            ?.await()
    }

    suspend fun saveUserProfile(profile: UserProfile) {
        if (!connectionStatus.isFirebaseConfigured || profile.uid.isBlank()) return
        val payload = mapOf(
            "uid" to profile.uid,
            "displayName" to profile.displayName,
            "email" to profile.email,
            "emailLowercase" to profile.email.lowercase(),
            "updatedAtMillis" to System.currentTimeMillis()
        ) + if (profile.fcmToken.isNotBlank()) mapOf("fcmToken" to profile.fcmToken) else emptyMap()

        firestore?.collection("users")
            ?.document(profile.uid)
            ?.set(payload, SetOptions.merge())
            ?.await()
    }
}

class ContactsRepository(
    private val connectionStatus: FirebaseConnectionStatus
) {
    private val firestore: FirebaseFirestore?
        get() = if (connectionStatus.isFirebaseConfigured) FirebaseFirestore.getInstance() else null

    // Armazenamento em memória para uso imediato antes de configurar o Firebase
    private val localContactsFlow = MutableStateFlow<List<Contact>>(
        listOf(
            Contact(
                uid = "demo-contact-1",
                displayName = "Mariana Silva (Demo)",
                email = "mariana@exemplo.com",
                addedAtMillis = System.currentTimeMillis()
            )
        )
    )

    val localContacts: StateFlow<List<Contact>> = localContactsFlow.asStateFlow()

    fun observeContacts(ownerUid: String): Flow<List<Contact>> {
        if (!connectionStatus.isFirebaseConfigured) {
            return localContactsFlow.asStateFlow()
        }
        return callbackFlow {
            val registration = firestore!!.collection("users")
                .document(ownerUid)
                .collection("contacts")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        return@addSnapshotListener
                    }
                    val contacts = snapshot?.toObjects(Contact::class.java)
                        ?.sortedBy { it.displayName.lowercase() }
                        .orEmpty()
                    trySend(contacts)
                }
            awaitClose { registration.remove() }
        }
    }

    suspend fun addContactByEmail(
        ownerUid: String,
        ownerEmail: String,
        targetEmail: String
    ): Result<Contact> = runCatching {
        val cleanTarget = targetEmail.trim().lowercase()
        require(cleanTarget.contains("@")) { "Informe um e-mail válido para buscar." }
        require(cleanTarget != ownerEmail.trim().lowercase()) {
            "Você não pode adicionar seu próprio e-mail como contato."
        }

        if (!connectionStatus.isFirebaseConfigured) {
            val existing = localContactsFlow.value.any { it.email.lowercase() == cleanTarget }
            require(!existing) { "Este contato já está na sua lista." }

            val generatedName = cleanTarget.substringBefore('@')
                .replace('.', ' ')
                .split(' ')
                .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }

            val newContact = Contact(
                uid = "local-contact-${UUID.randomUUID()}",
                displayName = generatedName,
                email = cleanTarget,
                addedAtMillis = System.currentTimeMillis()
            )
            localContactsFlow.value = (localContactsFlow.value + newContact)
                .sortedBy { it.displayName.lowercase() }
            return@runCatching newContact
        }

        val db = firestore!!
        val querySnap = db.collection("users")
            .whereEqualTo("emailLowercase", cleanTarget)
            .limit(1)
            .get()
            .await()

        require(!querySnap.isEmpty) {
            "Nenhum usuário do Cheguei encontrado com o e-mail $cleanTarget."
        }

        val foundDoc = querySnap.documents.first()
        val foundUid = foundDoc.id
        require(foundUid != ownerUid) { "Você não pode adicionar a si mesmo." }

        val contact = Contact(
            uid = foundUid,
            displayName = foundDoc.getString("displayName")
                ?.takeIf { it.isNotBlank() }
                ?: cleanTarget.substringBefore('@'),
            email = foundDoc.getString("email") ?: cleanTarget,
            addedAtMillis = System.currentTimeMillis()
        )

        db.collection("users")
            .document(ownerUid)
            .collection("contacts")
            .document(foundUid)
            .set(contact)
            .await()

        contact
    }

    suspend fun removeContact(ownerUid: String, contactUid: String): Result<Unit> = runCatching {
        if (!connectionStatus.isFirebaseConfigured) {
            localContactsFlow.value = localContactsFlow.value.filterNot { it.uid == contactUid }
            return@runCatching
        }

        firestore!!.collection("users")
            .document(ownerUid)
            .collection("contacts")
            .document(contactUid)
            .delete()
            .await()
    }
}

class TripRepository(
    private val connectionStatus: FirebaseConnectionStatus,
    private val pushRelayClient: PushRelayClient
) {
    private val firestore: FirebaseFirestore?
        get() = if (connectionStatus.isFirebaseConfigured) FirebaseFirestore.getInstance() else null

    private val localTripsFlow = MutableStateFlow<List<ArrivalTrip>>(emptyList())

    fun observeActiveOutgoingTrip(travelerUid: String): Flow<ArrivalTrip?> {
        return observeOutgoingTrips(travelerUid).map { trips ->
            trips.firstOrNull { it.status == TripStatus.EN_ROUTE }
        }
    }

    fun observeOutgoingTrips(travelerUid: String): Flow<List<ArrivalTrip>> {
        if (!connectionStatus.isFirebaseConfigured) {
            return localTripsFlow.map { trips ->
                trips.filter { it.travelerUid == travelerUid }
                    .sortedByDescending { it.createdAtMillis }
            }
        }

        return callbackFlow {
            val registration = firestore!!.collection("trips")
                .whereEqualTo("travelerUid", travelerUid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) return@addSnapshotListener
                    val list = snapshot?.documents
                        ?.mapNotNull { doc -> docToArrivalTrip(doc.id, doc.data) }
                        ?.sortedByDescending { it.createdAtMillis }
                        ?.take(40)
                        .orEmpty()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeIncomingTrips(recipientUid: String): Flow<List<ArrivalTrip>> {
        if (!connectionStatus.isFirebaseConfigured) {
            return localTripsFlow.map { trips ->
                trips.filter { recipientUid in it.recipientUids }
                    .sortedByDescending { it.createdAtMillis }
            }
        }

        return callbackFlow {
            val registration = firestore!!.collection("trips")
                .whereArrayContains("recipientUids", recipientUid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) return@addSnapshotListener
                    val list = snapshot?.documents
                        ?.mapNotNull { doc -> docToArrivalTrip(doc.id, doc.data) }
                        ?.sortedByDescending { it.createdAtMillis }
                        ?.take(40)
                        .orEmpty()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    suspend fun createTrip(trip: ArrivalTrip): Result<ArrivalTrip> = runCatching {
        val cleanDest = trip.destinationName.trim().take(250)
        require(cleanDest.isNotBlank()) { "Informe o nome do local designado." }
        require(trip.recipientUids.isNotEmpty()) {
            "Selecione ao menos 1 contato para receber o aviso de chegada."
        }
        require(trip.recipientUids.size <= 20) {
            "Selecione no máximo 20 contatos por trajeto."
        }
        require(trip.radiusMeters in 20f..5000f) {
            "O raio deve estar entre 20m e 5000m."
        }

        if (!connectionStatus.isFirebaseConfigured) {
            val localTrip = trip.copy(
                id = "local-trip-${UUID.randomUUID()}",
                destinationName = cleanDest,
                status = TripStatus.EN_ROUTE,
                createdAtMillis = System.currentTimeMillis(),
                arrivedAtMillis = null
            )
            localTripsFlow.value = localTripsFlow.value
                .map { existing ->
                    if (existing.travelerUid == trip.travelerUid && existing.status == TripStatus.EN_ROUTE) {
                        existing.copy(status = TripStatus.CANCELLED)
                    } else {
                        existing
                    }
                } + localTrip
            return@runCatching localTrip
        }

        val db = firestore!!
        val docRef = db.collection("trips").document()
        val now = System.currentTimeMillis()
        val finalTrip = trip.copy(
            id = docRef.id,
            destinationName = cleanDest,
            status = TripStatus.EN_ROUTE,
            createdAtMillis = now,
            arrivedAtMillis = null
        )

        val payload = mapOf(
            "id" to finalTrip.id,
            "travelerUid" to finalTrip.travelerUid,
            "travelerName" to finalTrip.travelerName.trim().take(100).ifBlank { "Contato" },
            "recipientUids" to finalTrip.recipientUids,
            "destinationName" to finalTrip.destinationName,
            "destinationLat" to finalTrip.destinationLat,
            "destinationLng" to finalTrip.destinationLng,
            "radiusMeters" to finalTrip.radiusMeters.toDouble(),
            "status" to TripStatus.EN_ROUTE.name,
            "createdAtMillis" to finalTrip.createdAtMillis,
            "arrivedAtMillis" to null
        )

        docRef.set(payload).await()
        finalTrip
    }

    suspend fun markTripArrived(
        tripId: String,
        arrivedAtMillis: Long = System.currentTimeMillis()
    ): Result<Unit> = runCatching {
        if (!connectionStatus.isFirebaseConfigured) {
            localTripsFlow.value = localTripsFlow.value.map {
                if (it.id == tripId) {
                    it.copy(status = TripStatus.ARRIVED, arrivedAtMillis = arrivedAtMillis)
                } else {
                    it
                }
            }
            return@runCatching
        }

        val docRef = firestore!!.collection("trips").document(tripId)
        val snap = runCatching { docRef.get().await() }.getOrNull()
        val currentStatus = snap?.getString("status")

        if (currentStatus == null || currentStatus == TripStatus.EN_ROUTE.name) {
            docRef.update(
                mapOf(
                    "status" to TripStatus.ARRIVED.name,
                    "arrivedAtMillis" to arrivedAtMillis
                )
            ).await()
        }

        // Dispara o Worker gratuito de Push FCM HTTP v1 (caso configurado em local.properties)
        pushRelayClient.triggerArrivalPush(tripId)
    }

    suspend fun cancelTrip(tripId: String): Result<Unit> = runCatching {
        if (!connectionStatus.isFirebaseConfigured) {
            localTripsFlow.value = localTripsFlow.value.map {
                if (it.id == tripId) it.copy(status = TripStatus.CANCELLED) else it
            }
            return@runCatching
        }

        firestore!!.collection("trips")
            .document(tripId)
            .update("status", TripStatus.CANCELLED.name)
            .await()
    }

    private fun docToArrivalTrip(docId: String, data: Map<String, Any>?): ArrivalTrip? {
        if (data == null) return null
        val statusStr = data["status"] as? String ?: TripStatus.EN_ROUTE.name
        val parsedStatus = runCatching { TripStatus.valueOf(statusStr) }
            .getOrDefault(TripStatus.EN_ROUTE)
        @Suppress("UNCHECKED_CAST")
        val recipients = (data["recipientUids"] as? List<*>)
            ?.mapNotNull { it as? String }
            .orEmpty()

        return ArrivalTrip(
            id = (data["id"] as? String)?.ifBlank { docId } ?: docId,
            travelerUid = data["travelerUid"] as? String ?: return null,
            travelerName = data["travelerName"] as? String ?: "Contato",
            recipientUids = recipients,
            destinationName = data["destinationName"] as? String ?: "Local designado",
            destinationLat = (data["destinationLat"] as? Number)?.toDouble() ?: 0.0,
            destinationLng = (data["destinationLng"] as? Number)?.toDouble() ?: 0.0,
            radiusMeters = (data["radiusMeters"] as? Number)?.toFloat() ?: 120f,
            status = parsedStatus,
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            arrivedAtMillis = (data["arrivedAtMillis"] as? Number)?.toLong()
        )
    }
}

object SavedDestinationsCodec {
    private const val MATCH_DISTANCE_METERS = 30.0

    private fun b64Encode(text: String): String {
        return Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(text.toByteArray(StandardCharsets.UTF_8))
    }

    private fun b64Decode(encoded: String): String {
        return String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8)
    }

    fun encodeList(items: List<SavedDestination>): String {
        return items.joinToString("\n") { item ->
            val recipientsEncoded = item.defaultRecipientUids
                .filter { it.isNotBlank() }
                .take(20)
                .joinToString(",") { b64Encode(it) }
            listOf(
                b64Encode(item.id),
                b64Encode(item.name),
                item.latitude.toString(),
                item.longitude.toString(),
                item.radiusMeters.toString(),
                recipientsEncoded,
                item.updatedAtMillis.toString()
            ).joinToString("\t")
        }
    }

    fun decodeList(raw: String?): List<SavedDestination> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                runCatching {
                    val parts = line.split("\t")
                    if (parts.size < 7) return@runCatching null
                    val id = b64Decode(parts[0])
                    val name = b64Decode(parts[1])
                    if (id.isBlank() || name.isBlank()) return@runCatching null
                    val lat = parts[2].toDouble()
                    val lng = parts[3].toDouble()
                    val radius = parts[4].toFloat()
                    val recipients = if (parts[5].isBlank()) {
                        emptyList()
                    } else {
                        parts[5].split(",").mapNotNull { token ->
                            b64Decode(token).takeIf { it.isNotBlank() }
                        }
                    }
                    val updatedAt = parts[6].toLong()
                    SavedDestination(
                        id = id,
                        name = name,
                        latitude = lat,
                        longitude = lng,
                        radiusMeters = radius,
                        defaultRecipientUids = recipients,
                        updatedAtMillis = updatedAt
                    )
                }.getOrNull()
            }
            .sortedByDescending { it.updatedAtMillis }
            .toList()
    }

    fun findMatchingByNameOrId(
        existing: List<SavedDestination>,
        explicitId: String?,
        name: String
    ): SavedDestination? {
        if (!explicitId.isNullOrBlank()) {
            existing.firstOrNull { it.id == explicitId }?.let { return it }
        }
        val normalized = name.trim().lowercase()
        if (normalized.isBlank()) return null
        return existing.firstOrNull { it.name.trim().lowercase() == normalized }
    }

    fun isSamePlaceSaved(
        existing: List<SavedDestination>,
        name: String,
        lat: Double,
        lng: Double
    ): SavedDestination? {
        val cleanName = name.trim().lowercase()
        if (cleanName.isBlank()) return null
        return existing.firstOrNull { saved ->
            saved.name.trim().lowercase() == cleanName &&
                ArrivalDetectionEvaluator.haversineMeters(
                    saved.latitude,
                    saved.longitude,
                    lat,
                    lng
                ) <= MATCH_DISTANCE_METERS
        }
    }

    fun validateAndPrepareUpsert(
        existing: List<SavedDestination>,
        candidate: SavedDestination,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<List<SavedDestination>, SavedDestination> {
        val cleanName = candidate.name.trim().take(250)
        require(cleanName.isNotBlank()) { "Informe um nome para salvar o destino (ex: Casa, Trabalho)." }
        require(candidate.latitude in -90.0..90.0 && candidate.longitude in -180.0..180.0) {
            "Coordenadas do destino inválidas."
        }
        val validRadius = candidate.radiusMeters.coerceIn(20f, 5000f)
        val cleanRecipients = candidate.defaultRecipientUids
            .map { it.trim() }
            .filter { it.isNotBlank() && it.length <= 128 }
            .distinct()
            .take(20)

        val matched = findMatchingByNameOrId(existing, candidate.id, cleanName)
        val resolvedId = matched?.id
            ?: candidate.id.trim().takeIf { it.isNotBlank() }
            ?: "dest-${UUID.randomUUID()}"

        val finalItem = SavedDestination(
            id = resolvedId,
            name = cleanName,
            latitude = candidate.latitude,
            longitude = candidate.longitude,
            radiusMeters = validRadius,
            defaultRecipientUids = if (cleanRecipients.isNotEmpty()) {
                cleanRecipients
            } else {
                matched?.defaultRecipientUids.orEmpty()
            },
            updatedAtMillis = nowMillis
        )

        val updatedList = (existing.filterNot { it.id == resolvedId } + finalItem)
            .sortedByDescending { it.updatedAtMillis }

        return updatedList to finalItem
    }

    fun mergeLocalAndRemote(
        local: List<SavedDestination>,
        remote: List<SavedDestination>,
        deletedIds: Set<String> = emptySet()
    ): List<SavedDestination> {
        if (remote.isEmpty()) {
            return local
                .filterNot { it.id in deletedIds }
                .sortedByDescending { it.updatedAtMillis }
        }
        val combinedById = linkedMapOf<String, SavedDestination>()
        (local + remote)
            .filterNot { it.id in deletedIds }
            .forEach { item ->
                val current = combinedById[item.id]
                if (current == null || item.updatedAtMillis >= current.updatedAtMillis) {
                    combinedById[item.id] = item
                }
            }

        // Deduplicate by normalized name keeping the most recently updated entry
        val deduplicatedByName = linkedMapOf<String, SavedDestination>()
        combinedById.values
            .sortedByDescending { it.updatedAtMillis }
            .forEach { item ->
                val key = item.name.trim().lowercase()
                if (key.isNotBlank() && key !in deduplicatedByName) {
                    deduplicatedByName[key] = item
                }
            }

        return deduplicatedByName.values.sortedByDescending { it.updatedAtMillis }
    }

    data class QuickTripShortcut(
        val destination: SavedDestination,
        val recipientUids: List<String>,
        val recipientSummary: String
    )

    fun buildHomeQuickShortcuts(
        savedDestinations: List<SavedDestination>,
        contacts: List<Contact>,
        recentOutgoingTrips: List<ArrivalTrip> = emptyList(),
        maxShortcuts: Int = 2
    ): List<QuickTripShortcut> {
        if (savedDestinations.isEmpty() || maxShortcuts <= 0) return emptyList()

        val contactsByUid = contacts.associateBy { it.uid }
        val sortedSaved = savedDestinations.sortedByDescending { it.updatedAtMillis }

        val mapped = sortedSaved.map { dest ->
            val directUids = if (contactsByUid.isNotEmpty()) {
                dest.defaultRecipientUids.filter { it in contactsByUid }
            } else {
                dest.defaultRecipientUids.filter { it.isNotBlank() }
            }

            val fallbackFromHistory = if (directUids.isEmpty()) {
                val matchingTrip = recentOutgoingTrips.firstOrNull { trip ->
                    isSamePlaceSaved(listOf(dest), trip.destinationName, trip.destinationLat, trip.destinationLng) != null ||
                        trip.destinationName.trim().equals(dest.name.trim(), ignoreCase = true)
                }
                val historyUids = matchingTrip?.recipientUids.orEmpty()
                if (contactsByUid.isNotEmpty()) {
                    historyUids.filter { it in contactsByUid }
                } else {
                    historyUids.filter { it.isNotBlank() }
                }
            } else {
                emptyList()
            }

            val resolvedUids = when {
                directUids.isNotEmpty() -> directUids
                fallbackFromHistory.isNotEmpty() -> fallbackFromHistory
                contacts.size == 1 -> listOf(contacts.first().uid)
                else -> emptyList()
            }

            val summary = if (resolvedUids.isEmpty()) {
                "Toque para selecionar contato"
            } else {
                val names = resolvedUids.mapNotNull { contactsByUid[it]?.displayName }
                when {
                    names.isEmpty() -> "${resolvedUids.size} contato(s)"
                    names.size <= 2 -> names.joinToString(", ")
                    else -> "${names.first()} +${names.size - 1}"
                }
            }

            QuickTripShortcut(
                destination = dest,
                recipientUids = resolvedUids,
                recipientSummary = summary
            )
        }

        val readyWithContacts = mapped.filter { it.recipientUids.isNotEmpty() }
        val withoutContacts = mapped.filter { it.recipientUids.isEmpty() }
        return (readyWithContacts + withoutContacts).take(maxShortcuts)
    }
}

class SavedDestinationsRepository(
    context: Context,
    private val connectionStatus: FirebaseConnectionStatus
) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val firestore: FirebaseFirestore?
        get() = if (connectionStatus.isFirebaseConfigured) FirebaseFirestore.getInstance() else null

    private val cacheByOwnerFlow = MutableStateFlow<Map<String, List<SavedDestination>>>(emptyMap())

    @Synchronized
    private fun loadDeletedIds(ownerUid: String): Set<String> {
        if (ownerUid.isBlank()) return emptySet()
        return prefs.getStringSet(deletedPrefKey(ownerUid), emptySet()).orEmpty().toSet()
    }

    @Synchronized
    private fun markDeletedId(ownerUid: String, destinationId: String, deleted: Boolean) {
        if (ownerUid.isBlank() || destinationId.isBlank()) return
        val current = loadDeletedIds(ownerUid)
        val next = if (deleted) current + destinationId else current - destinationId
        prefs.edit().putStringSet(deletedPrefKey(ownerUid), next).commit()
    }

    @Synchronized
    private fun loadLocalList(ownerUid: String): List<SavedDestination> {
        if (ownerUid.isBlank()) return emptyList()
        val cached = cacheByOwnerFlow.value[ownerUid]
        if (cached != null) return cached
        val raw = prefs.getString(prefKey(ownerUid), null)
        val deletedIds = loadDeletedIds(ownerUid)
        val decoded = SavedDestinationsCodec.decodeList(raw)
            .filterNot { it.id in deletedIds }
        cacheByOwnerFlow.value = cacheByOwnerFlow.value + (ownerUid to decoded)
        return decoded
    }

    @Synchronized
    private fun persistLocalList(ownerUid: String, list: List<SavedDestination>) {
        if (ownerUid.isBlank()) return
        val sorted = list.sortedByDescending { it.updatedAtMillis }
        prefs.edit()
            .putString(prefKey(ownerUid), SavedDestinationsCodec.encodeList(sorted))
            .commit()
        cacheByOwnerFlow.value = cacheByOwnerFlow.value + (ownerUid to sorted)
    }

    fun observeSavedDestinations(ownerUid: String): Flow<List<SavedDestination>> {
        if (ownerUid.isBlank()) {
            return MutableStateFlow(emptyList())
        }
        loadLocalList(ownerUid)

        return channelFlow {
            // Emite imediatamente a lista local e qualquer atualização subsequente em tempo real
            val localCollectorJob = launch {
                cacheByOwnerFlow
                    .map { map -> map[ownerUid].orEmpty() }
                    .distinctUntilChanged()
                    .collect { items -> send(items) }
            }

            // Sincronização oportunista com o Firestore (não bloqueia nem apaga dados locais se offline ou sem regras remotas publicadas)
            val registration = if (connectionStatus.isFirebaseConfigured) {
                runCatching {
                    firestore?.collection("users")
                        ?.document(ownerUid)
                        ?.collection(SUBCOLLECTION_NAME)
                        ?.addSnapshotListener { snapshot, error ->
                            if (error != null || snapshot == null) {
                                return@addSnapshotListener
                            }
                            val deletedIds = loadDeletedIds(ownerUid)
                            val remoteList = snapshot.documents
                                .mapNotNull { doc -> docToSavedDestination(doc.id, doc.data) }
                            val localList = loadLocalList(ownerUid)
                            val merged = SavedDestinationsCodec.mergeLocalAndRemote(
                                local = localList,
                                remote = remoteList,
                                deletedIds = deletedIds
                            )
                            if (merged != localList) {
                                persistLocalList(ownerUid, merged)
                            }
                        }
                }.getOrNull()
            } else {
                null
            }

            awaitClose {
                registration?.remove()
                localCollectorJob.cancel()
            }
        }
    }

    suspend fun saveDestination(
        ownerUid: String,
        destination: SavedDestination
    ): Result<SavedDestination> = runCatching {
        require(ownerUid.isNotBlank()) { "Usuário inválido para salvar destino." }

        val existing = loadLocalList(ownerUid)
        val candidateWithId = if (
            connectionStatus.isFirebaseConfigured &&
            SavedDestinationsCodec.findMatchingByNameOrId(existing, destination.id, destination.name) == null &&
            destination.id.isBlank()
        ) {
            val generatedId = runCatching {
                firestore?.collection("users")
                    ?.document(ownerUid)
                    ?.collection(SUBCOLLECTION_NAME)
                    ?.document()
                    ?.id
            }.getOrNull().orEmpty()
            if (generatedId.isNotBlank()) destination.copy(id = generatedId) else destination
        } else {
            destination
        }

        val (updatedList, savedItem) = SavedDestinationsCodec.validateAndPrepareUpsert(
            existing = existing,
            candidate = candidateWithId
        )

        // Salva localmente primeiro para disponibilidade imediata na UI e funcionamento offline garantido
        markDeletedId(ownerUid, savedItem.id, deleted = false)
        persistLocalList(ownerUid, updatedList)

        if (connectionStatus.isFirebaseConfigured) {
            val payload = mapOf(
                "id" to savedItem.id,
                "name" to savedItem.name,
                "latitude" to savedItem.latitude,
                "longitude" to savedItem.longitude,
                "radiusMeters" to savedItem.radiusMeters.toDouble(),
                "defaultRecipientUids" to savedItem.defaultRecipientUids,
                "updatedAtMillis" to savedItem.updatedAtMillis
            )
            runCatching {
                firestore?.collection("users")
                    ?.document(ownerUid)
                    ?.collection(SUBCOLLECTION_NAME)
                    ?.document(savedItem.id)
                    ?.set(payload)
                    ?.await()
            }
        }

        savedItem
    }

    suspend fun removeDestination(
        ownerUid: String,
        destinationId: String
    ): Result<Unit> = runCatching {
        if (ownerUid.isBlank() || destinationId.isBlank()) return@runCatching

        markDeletedId(ownerUid, destinationId, deleted = true)
        val updated = loadLocalList(ownerUid).filterNot { it.id == destinationId }
        persistLocalList(ownerUid, updated)

        if (connectionStatus.isFirebaseConfigured) {
            runCatching {
                firestore?.collection("users")
                    ?.document(ownerUid)
                    ?.collection(SUBCOLLECTION_NAME)
                    ?.document(destinationId)
                    ?.delete()
                    ?.await()
            }
        }
    }

    private fun docToSavedDestination(docId: String, data: Map<String, Any>?): SavedDestination? {
        if (data == null) return null
        val name = (data["name"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        @Suppress("UNCHECKED_CAST")
        val recipients = (data["defaultRecipientUids"] as? List<*>)
            ?.mapNotNull { it as? String }
            .orEmpty()

        return SavedDestination(
            id = (data["id"] as? String)?.ifBlank { docId } ?: docId,
            name = name,
            latitude = (data["latitude"] as? Number)?.toDouble() ?: 0.0,
            longitude = (data["longitude"] as? Number)?.toDouble() ?: 0.0,
            radiusMeters = (data["radiusMeters"] as? Number)?.toFloat() ?: 120f,
            defaultRecipientUids = recipients,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L
        )
    }

    companion object {
        private const val PREFS_NAME = "cheguei_saved_destinations"
        private const val SUBCOLLECTION_NAME = "saved_destinations"
        private fun prefKey(ownerUid: String): String = "saved_dest_$ownerUid"
        private fun deletedPrefKey(ownerUid: String): String = "deleted_dest_$ownerUid"
    }
}
