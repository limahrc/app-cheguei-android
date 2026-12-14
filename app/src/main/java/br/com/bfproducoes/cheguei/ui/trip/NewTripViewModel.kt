package br.com.bfproducoes.cheguei.ui.trip

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import br.com.bfproducoes.cheguei.data.location.LocationSearchService
import br.com.bfproducoes.cheguei.data.location.PlaceSuggestion
import br.com.bfproducoes.cheguei.data.repository.SavedDestinationsRepository
import br.com.bfproducoes.cheguei.data.repository.TripRepository
import br.com.bfproducoes.cheguei.domain.model.ArrivalTrip
import br.com.bfproducoes.cheguei.domain.model.SavedDestination
import br.com.bfproducoes.cheguei.domain.model.TripStatus
import br.com.bfproducoes.cheguei.domain.model.UserProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class TripDraftPreset(
    val savedDestinationId: String? = null,
    val destinationName: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Float,
    val recipientUids: List<String> = emptyList()
)

data class NewTripUiState(
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val suggestions: List<PlaceSuggestion> = emptyList(),
    val destinationName: String = "",
    val selectedLat: Double = -20.3155,
    val selectedLng: Double = -40.3128,
    val radiusMeters: Float = 120f,
    val cameraRecenterKey: Int = 0,
    val selectedRecipientUids: Set<String> = emptySet(),
    val selectedSavedDestinationId: String? = null,
    val saveDestinationOnStart: Boolean = false,
    val isSavingDestination: Boolean = false,
    val isLocatingCurrentPosition: Boolean = false,
    val isCreatingTrip: Boolean = false,
    val infoMessage: String? = null,
    val errorMessage: String? = null
)

class NewTripViewModel(
    private val currentUser: UserProfile,
    private val tripRepository: TripRepository,
    private val savedDestinationsRepository: SavedDestinationsRepository,
    private val locationSearchService: LocationSearchService,
    initialPreset: TripDraftPreset? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        if (initialPreset != null) {
            NewTripUiState(
                destinationName = initialPreset.destinationName,
                selectedLat = initialPreset.latitude,
                selectedLng = initialPreset.longitude,
                radiusMeters = normalizeSliderRadius(initialPreset.radiusMeters),
                cameraRecenterKey = 1,
                selectedRecipientUids = initialPreset.recipientUids.toSet(),
                selectedSavedDestinationId = initialPreset.savedDestinationId
            )
        } else {
            NewTripUiState()
        }
    )
    val uiState: StateFlow<NewTripUiState> = _uiState.asStateFlow()

    private var reverseGeocodeJob: Job? = null
    private var currentLocationJob: Job? = null

    init {
        if (initialPreset == null && locationSearchService.hasLocationPermission()) {
            centerOnCurrentLocation(fillDestinationName = false)
        }
    }

    fun onSearchQueryChange(value: String) {
        _uiState.update { it.copy(searchQuery = value, errorMessage = null, infoMessage = null) }
    }

    fun searchAddress() {
        val query = _uiState.value.searchQuery
        if (_uiState.value.isSearching) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, errorMessage = null, infoMessage = null) }
            locationSearchService.searchPlaces(query).fold(
                onSuccess = { results ->
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            suggestions = results,
                            errorMessage = if (results.isEmpty()) {
                                "Nenhum endereço encontrado para \"$query\". Tente outro termo ou toque direto no mapa."
                            } else {
                                null
                            }
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            errorMessage = err.localizedMessage ?: "Falha ao buscar endereço."
                        )
                    }
                }
            )
        }
    }

    fun selectSuggestion(suggestion: PlaceSuggestion) {
        currentLocationJob?.cancel()
        reverseGeocodeJob?.cancel()
        _uiState.update {
            it.copy(
                selectedLat = suggestion.lat,
                selectedLng = suggestion.lng,
                destinationName = suggestion.title,
                selectedSavedDestinationId = null,
                isLocatingCurrentPosition = false,
                suggestions = emptyList(),
                cameraRecenterKey = it.cameraRecenterKey + 1,
                infoMessage = null,
                errorMessage = null
            )
        }
    }

    fun selectSavedDestination(
        destination: SavedDestination,
        availableContactUids: Set<String>
    ) {
        currentLocationJob?.cancel()
        reverseGeocodeJob?.cancel()
        _uiState.update { current ->
            val matchedRecipients = destination.defaultRecipientUids
                .filter { uid -> availableContactUids.isEmpty() || uid in availableContactUids }
                .toSet()

            current.copy(
                selectedLat = destination.latitude,
                selectedLng = destination.longitude,
                destinationName = destination.name,
                radiusMeters = normalizeSliderRadius(destination.radiusMeters),
                selectedRecipientUids = if (matchedRecipients.isNotEmpty()) {
                    matchedRecipients
                } else {
                    current.selectedRecipientUids
                },
                selectedSavedDestinationId = destination.id,
                saveDestinationOnStart = false,
                isLocatingCurrentPosition = false,
                suggestions = emptyList(),
                cameraRecenterKey = current.cameraRecenterKey + 1,
                infoMessage = "Destino \"${destination.name}\" selecionado!",
                errorMessage = null
            )
        }
    }

    fun saveAndSelectFromRecentTrip(
        trip: ArrivalTrip,
        availableContactUids: Set<String>
    ) {
        currentLocationJob?.cancel()
        reverseGeocodeJob?.cancel()
        viewModelScope.launch {
            val candidate = SavedDestination(
                name = trip.destinationName,
                latitude = trip.destinationLat,
                longitude = trip.destinationLng,
                radiusMeters = normalizeSliderRadius(trip.radiusMeters),
                defaultRecipientUids = trip.recipientUids
            )
            savedDestinationsRepository.saveDestination(currentUser.uid, candidate).fold(
                onSuccess = { saved ->
                    selectSavedDestination(saved, availableContactUids)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            errorMessage = err.localizedMessage ?: "Não foi possível salvar o local recente."
                        )
                    }
                }
            )
        }
    }

    fun syncAvailableContacts(availableContactUids: Set<String>) {
        if (availableContactUids.isEmpty()) return
        _uiState.update { current ->
            val filtered = current.selectedRecipientUids.intersect(availableContactUids)
            if (filtered.size == current.selectedRecipientUids.size) {
                current
            } else {
                current.copy(selectedRecipientUids = filtered)
            }
        }
    }

    fun onMapPointSelected(lat: Double, lng: Double) {
        currentLocationJob?.cancel()
        _uiState.update {
            it.copy(
                selectedLat = lat,
                selectedLng = lng,
                selectedSavedDestinationId = null,
                isLocatingCurrentPosition = false,
                suggestions = emptyList(),
                infoMessage = null,
                errorMessage = null
            )
        }
        reverseGeocodeJob?.cancel()
        reverseGeocodeJob = viewModelScope.launch {
            val label = locationSearchService.reverseGeocodeLabel(lat, lng)
            _uiState.update { it.copy(destinationName = label) }
        }
    }

    fun centerOnCurrentLocation(fillDestinationName: Boolean = true) {
        if (_uiState.value.isLocatingCurrentPosition) return

        currentLocationJob?.cancel()
        currentLocationJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isLocatingCurrentPosition = true, errorMessage = null, infoMessage = null)
            }
            val coords = locationSearchService.getCurrentCoordinates()
            if (coords == null) {
                _uiState.update {
                    it.copy(
                        isLocatingCurrentPosition = false,
                        errorMessage = if (fillDestinationName) {
                            "Não foi possível obter o GPS atual. Verifique se a localização do aparelho está ligada."
                        } else {
                            null
                        }
                    )
                }
                return@launch
            }

            // Se o usuário já escolheu um destino salvo enquanto o GPS inicial carregava, não sobrescreve
            if (!fillDestinationName && _uiState.value.selectedSavedDestinationId != null) {
                _uiState.update { it.copy(isLocatingCurrentPosition = false) }
                return@launch
            }

            val (lat, lng) = coords
            _uiState.update {
                it.copy(
                    selectedLat = lat,
                    selectedLng = lng,
                    selectedSavedDestinationId = if (fillDestinationName) null else it.selectedSavedDestinationId,
                    cameraRecenterKey = it.cameraRecenterKey + 1,
                    isLocatingCurrentPosition = false
                )
            }
            if (fillDestinationName) {
                val label = locationSearchService.reverseGeocodeLabel(lat, lng)
                _uiState.update { it.copy(destinationName = label) }
            }
        }
    }

    fun onDestinationNameChange(value: String) {
        _uiState.update { it.copy(destinationName = value, errorMessage = null, infoMessage = null) }
    }

    fun onRadiusChange(rawValue: Float) {
        _uiState.update {
            it.copy(radiusMeters = normalizeSliderRadius(rawValue), infoMessage = null)
        }
    }

    fun onToggleSaveDestinationOnStart(checked: Boolean) {
        _uiState.update {
            it.copy(saveDestinationOnStart = checked, errorMessage = null, infoMessage = null)
        }
    }

    fun saveCurrentDestinationNow() {
        val current = _uiState.value
        if (current.isSavingDestination) return
        if (current.destinationName.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Dê um nome ao local (ex: Casa, Trabalho) antes de salvar.")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingDestination = true, errorMessage = null, infoMessage = null) }
            val candidate = SavedDestination(
                id = current.selectedSavedDestinationId.orEmpty(),
                name = current.destinationName,
                latitude = current.selectedLat,
                longitude = current.selectedLng,
                radiusMeters = current.radiusMeters,
                defaultRecipientUids = current.selectedRecipientUids.toList()
            )
            savedDestinationsRepository.saveDestination(currentUser.uid, candidate).fold(
                onSuccess = { saved ->
                    _uiState.update {
                        it.copy(
                            isSavingDestination = false,
                            selectedSavedDestinationId = saved.id,
                            saveDestinationOnStart = false,
                            infoMessage = "Destino \"${saved.name}\" salvo para acesso rápido!"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSavingDestination = false,
                            errorMessage = err.localizedMessage ?: "Não foi possível salvar o destino."
                        )
                    }
                }
            )
        }
    }

    fun removeSavedDestination(destinationId: String) {
        viewModelScope.launch {
            savedDestinationsRepository.removeDestination(currentUser.uid, destinationId)
            _uiState.update { current ->
                if (current.selectedSavedDestinationId == destinationId) {
                    current.copy(selectedSavedDestinationId = null, infoMessage = null)
                } else {
                    current
                }
            }
        }
    }

    fun toggleRecipient(contactUid: String) {
        _uiState.update { state ->
            val updated = if (contactUid in state.selectedRecipientUids) {
                state.selectedRecipientUids - contactUid
            } else {
                state.selectedRecipientUids + contactUid
            }
            state.copy(selectedRecipientUids = updated, errorMessage = null)
        }
    }

    fun createAndStartTrip(
        existingSavedDestinations: List<SavedDestination> = emptyList(),
        onTripCreated: (ArrivalTrip) -> Unit
    ) {
        val current = _uiState.value
        if (current.isCreatingTrip) return

        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingTrip = true, errorMessage = null, infoMessage = null) }

            val draft = ArrivalTrip(
                travelerUid = currentUser.uid,
                travelerName = currentUser.displayName,
                recipientUids = current.selectedRecipientUids.toList(),
                destinationName = current.destinationName,
                destinationLat = current.selectedLat,
                destinationLng = current.selectedLng,
                radiusMeters = current.radiusMeters,
                status = TripStatus.EN_ROUTE
            )

            tripRepository.createTrip(draft).fold(
                onSuccess = { created ->
                    val matchedExisting = existingSavedDestinations.firstOrNull {
                        it.id == current.selectedSavedDestinationId
                    } ?: br.com.bfproducoes.cheguei.data.repository.SavedDestinationsCodec.isSamePlaceSaved(
                        existing = existingSavedDestinations,
                        name = created.destinationName,
                        lat = created.destinationLat,
                        lng = created.destinationLng
                    )

                    if (current.saveDestinationOnStart || current.selectedSavedDestinationId != null || matchedExisting != null) {
                        savedDestinationsRepository.saveDestination(
                            ownerUid = currentUser.uid,
                            destination = SavedDestination(
                                id = current.selectedSavedDestinationId ?: matchedExisting?.id.orEmpty(),
                                name = created.destinationName,
                                latitude = created.destinationLat,
                                longitude = created.destinationLng,
                                radiusMeters = created.radiusMeters,
                                defaultRecipientUids = created.recipientUids
                            )
                        )
                    }
                    _uiState.update { it.copy(isCreatingTrip = false) }
                    onTripCreated(created)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isCreatingTrip = false,
                            errorMessage = err.localizedMessage ?: "Não foi possível iniciar o trajeto."
                        )
                    }
                }
            )
        }
    }

    class Factory(
        private val currentUser: UserProfile,
        private val tripRepository: TripRepository,
        private val savedDestinationsRepository: SavedDestinationsRepository,
        private val locationSearchService: LocationSearchService,
        private val initialPreset: TripDraftPreset? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return NewTripViewModel(
                currentUser = currentUser,
                tripRepository = tripRepository,
                savedDestinationsRepository = savedDestinationsRepository,
                locationSearchService = locationSearchService,
                initialPreset = initialPreset
            ) as T
        }
    }

    companion object {
        private fun normalizeSliderRadius(rawValue: Float): Float {
            return ((rawValue / 10f).roundToInt() * 10).coerceIn(50, 500).toFloat()
        }
    }
}
