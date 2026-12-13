package br.com.bfproducoes.cheguei.ui.trip

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import br.com.bfproducoes.cheguei.data.location.LocationSearchService
import br.com.bfproducoes.cheguei.data.location.PlaceSuggestion
import br.com.bfproducoes.cheguei.data.repository.TripRepository
import br.com.bfproducoes.cheguei.domain.model.ArrivalTrip
import br.com.bfproducoes.cheguei.domain.model.TripStatus
import br.com.bfproducoes.cheguei.domain.model.UserProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
    val isLocatingCurrentPosition: Boolean = false,
    val isCreatingTrip: Boolean = false,
    val errorMessage: String? = null
)

class NewTripViewModel(
    private val currentUser: UserProfile,
    private val tripRepository: TripRepository,
    private val locationSearchService: LocationSearchService
) : ViewModel() {

    private val _uiState = MutableStateFlow(NewTripUiState())
    val uiState: StateFlow<NewTripUiState> = _uiState.asStateFlow()

    private var reverseGeocodeJob: Job? = null

    init {
        if (locationSearchService.hasLocationPermission()) {
            centerOnCurrentLocation(fillDestinationName = false)
        }
    }

    fun onSearchQueryChange(value: String) {
        _uiState.update { it.copy(searchQuery = value, errorMessage = null) }
    }

    fun searchAddress() {
        val query = _uiState.value.searchQuery
        if (_uiState.value.isSearching) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, errorMessage = null) }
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
        reverseGeocodeJob?.cancel()
        _uiState.update {
            it.copy(
                selectedLat = suggestion.lat,
                selectedLng = suggestion.lng,
                destinationName = suggestion.title,
                suggestions = emptyList(),
                cameraRecenterKey = it.cameraRecenterKey + 1,
                errorMessage = null
            )
        }
    }

    fun onMapPointSelected(lat: Double, lng: Double) {
        _uiState.update {
            it.copy(
                selectedLat = lat,
                selectedLng = lng,
                suggestions = emptyList(),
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

        viewModelScope.launch {
            _uiState.update { it.copy(isLocatingCurrentPosition = true, errorMessage = null) }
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

            val (lat, lng) = coords
            _uiState.update {
                it.copy(
                    selectedLat = lat,
                    selectedLng = lng,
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
        _uiState.update { it.copy(destinationName = value, errorMessage = null) }
    }

    fun onRadiusChange(rawValue: Float) {
        val rounded = ((rawValue / 10f).roundToInt() * 10).coerceIn(50, 500).toFloat()
        _uiState.update { it.copy(radiusMeters = rounded) }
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

    fun createAndStartTrip(onTripCreated: (ArrivalTrip) -> Unit) {
        val current = _uiState.value
        if (current.isCreatingTrip) return

        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingTrip = true, errorMessage = null) }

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
        private val locationSearchService: LocationSearchService
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return NewTripViewModel(currentUser, tripRepository, locationSearchService) as T
        }
    }
}
