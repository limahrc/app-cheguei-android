package br.com.bfproducoes.cheguei.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import br.com.bfproducoes.cheguei.di.AppContainer
import br.com.bfproducoes.cheguei.domain.model.ArrivalTrip
import br.com.bfproducoes.cheguei.domain.model.SavedDestination
import br.com.bfproducoes.cheguei.domain.model.TripStatus
import br.com.bfproducoes.cheguei.service.ArrivalTrackingService
import br.com.bfproducoes.cheguei.ui.auth.AuthScreen
import br.com.bfproducoes.cheguei.ui.auth.AuthViewModel
import br.com.bfproducoes.cheguei.ui.contacts.ContactsScreen
import br.com.bfproducoes.cheguei.ui.contacts.ContactsViewModel
import br.com.bfproducoes.cheguei.ui.history.TripHistoryScreen
import br.com.bfproducoes.cheguei.ui.home.HomeScreen
import br.com.bfproducoes.cheguei.ui.trip.NewTripScreen
import br.com.bfproducoes.cheguei.ui.trip.NewTripViewModel
import br.com.bfproducoes.cheguei.ui.trip.TripDraftPreset
import kotlinx.coroutines.launch

object ChegueiDestinations {
    const val HOME = "home"
    const val CONTACTS = "contacts"
    const val NEW_TRIP = "new_trip"
    const val HISTORY = "history"
}

@Composable
fun ChegueiNavGraph(container: AppContainer) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isFirebaseConfigured = container.firebaseStatus.isFirebaseConfigured

    val authViewModel: AuthViewModel = viewModel(
        factory = AuthViewModel.Factory(
            authRepository = container.authRepository,
            isFirebaseConfigured = isFirebaseConfigured
        )
    )

    val currentUser by authViewModel.currentUser.collectAsStateWithLifecycle()
    val authFormState by authViewModel.formState.collectAsStateWithLifecycle()

    val loggedUser = currentUser
    if (loggedUser == null) {
        AuthScreen(
            state = authFormState,
            isFirebaseConfigured = isFirebaseConfigured,
            onDisplayNameChange = authViewModel::onDisplayNameChange,
            onEmailChange = authViewModel::onEmailChange,
            onPasswordChange = authViewModel::onPasswordChange,
            onSubmit = authViewModel::submit,
            onToggleMode = authViewModel::toggleMode
        )
        return
    }

    val contactsViewModel: ContactsViewModel = viewModel(
        key = "contacts_${loggedUser.uid}",
        factory = ContactsViewModel.Factory(
            contactsRepository = container.contactsRepository,
            ownerUid = loggedUser.uid,
            ownerEmail = loggedUser.email
        )
    )
    val contacts by contactsViewModel.contacts.collectAsStateWithLifecycle()
    val contactsUiState by contactsViewModel.uiState.collectAsStateWithLifecycle()

    val savedDestinationsFlow = remember(loggedUser.uid) {
        container.savedDestinationsRepository.observeSavedDestinations(loggedUser.uid)
    }
    val savedDestinations by savedDestinationsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val outgoingTripsFlow = remember(loggedUser.uid) {
        container.tripRepository.observeOutgoingTrips(loggedUser.uid)
    }
    val outgoingTrips by outgoingTripsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val incomingTripsFlow = remember(loggedUser.uid) {
        container.tripRepository.observeIncomingTrips(loggedUser.uid)
    }
    val incomingTrips by incomingTripsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val activeTrip = remember(outgoingTrips) {
        outgoingTrips.firstOrNull { it.status == TripStatus.EN_ROUTE }
    }
    val liveTracking by container.trackingStateHolder.snapshot.collectAsStateWithLifecycle()
    val isGpsHardwareEnabled by remember {
        container.locationProviderMonitor.observeIsLocationEnabled()
    }.collectAsStateWithLifecycle(
        initialValue = container.locationProviderMonitor.isLocationEnabled()
    )

    // Monitora em tempo real chegadas destinadas ao usuário logado e dispara alerta local
    LaunchedEffect(loggedUser.uid, incomingTrips) {
        container.recipientArrivalMonitor.onIncomingTripsSnapshot(loggedUser.uid, incomingTrips)
    }

    // Retoma automaticamente o serviço de localização se existir um trajeto EN_ROUTE ativo ao reabrir o app
    LaunchedEffect(activeTrip?.id) {
        val currentActive = activeTrip
        if (currentActive != null &&
            liveTracking?.tripId != currentActive.id &&
            container.locationSearchService.hasLocationPermission()
        ) {
            ArrivalTrackingService.start(context, currentActive)
        }
    }

    val navController = rememberNavController()
    var pendingTripPreset by remember { mutableStateOf<TripDraftPreset?>(null) }
    var presetSessionId by remember { mutableIntStateOf(0) }
    var quickStartingDestinationId by remember { mutableStateOf<String?>(null) }
    var quickStartErrorMessage by remember { mutableStateOf<String?>(null) }

    fun openNewTripWithPreset(preset: TripDraftPreset?) {
        pendingTripPreset = preset
        presetSessionId += 1
        navController.navigate(ChegueiDestinations.NEW_TRIP)
    }

    NavHost(
        navController = navController,
        startDestination = ChegueiDestinations.HOME
    ) {
        composable(ChegueiDestinations.HOME) {
            Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                HomeScreen(
                    currentUser = loggedUser,
                    contacts = contacts,
                    savedDestinations = savedDestinations,
                    quickStartingDestinationId = quickStartingDestinationId,
                    quickStartErrorMessage = quickStartErrorMessage,
                    activeTrip = activeTrip,
                    recentOutgoingTrips = outgoingTrips,
                    incomingTrips = incomingTrips,
                    liveTracking = liveTracking,
                    isGpsHardwareEnabled = isGpsHardwareEnabled,
                    isFirebaseConfigured = isFirebaseConfigured,
                    isPushWorkerConfigured = container.pushRelayClient.isWorkerConfigured,
                    onNavigateToNewTrip = {
                        quickStartErrorMessage = null
                        openNewTripWithPreset(null)
                    },
                    onOpenSavedDestination = { saved ->
                        quickStartErrorMessage = null
                        openNewTripWithPreset(
                            TripDraftPreset(
                                savedDestinationId = saved.id,
                                destinationName = saved.name,
                                latitude = saved.latitude,
                                longitude = saved.longitude,
                                radiusMeters = saved.radiusMeters,
                                recipientUids = saved.defaultRecipientUids
                            )
                        )
                    },
                    onQuickStartSavedDestination = { saved, recipientUids ->
                        if (quickStartingDestinationId == null) {
                            quickStartingDestinationId = saved.id
                            quickStartErrorMessage = null
                            coroutineScope.launch {
                                activeTrip?.let { previousActive ->
                                    container.tripRepository.cancelTrip(previousActive.id)
                                    container.trackingStateHolder.clear(previousActive.id)
                                }
                                val draft = ArrivalTrip(
                                    travelerUid = loggedUser.uid,
                                    travelerName = loggedUser.displayName,
                                    recipientUids = recipientUids,
                                    destinationName = saved.name,
                                    destinationLat = saved.latitude,
                                    destinationLng = saved.longitude,
                                    radiusMeters = saved.radiusMeters,
                                    status = TripStatus.EN_ROUTE
                                )
                                container.tripRepository.createTrip(draft).fold(
                                    onSuccess = { createdTrip ->
                                        container.savedDestinationsRepository.saveDestination(
                                            ownerUid = loggedUser.uid,
                                            destination = saved.copy(
                                                defaultRecipientUids = recipientUids
                                            )
                                        )
                                        ArrivalTrackingService.start(context, createdTrip)
                                        quickStartingDestinationId = null
                                    },
                                    onFailure = { err ->
                                        quickStartingDestinationId = null
                                        quickStartErrorMessage = err.localizedMessage
                                            ?: "Não foi possível iniciar o trajeto salvo."
                                    }
                                )
                            }
                        }
                    },
                    onNavigateToContacts = { navController.navigate(ChegueiDestinations.CONTACTS) },
                    onNavigateToHistory = { navController.navigate(ChegueiDestinations.HISTORY) },
                    onConfirmArrivalNow = { trip ->
                        ArrivalTrackingService.confirmArrivalNow(context, trip)
                    },
                    onCancelActiveTrip = { trip ->
                        coroutineScope.launch {
                            container.tripRepository.cancelTrip(trip.id)
                            container.trackingStateHolder.clear(trip.id)
                            ArrivalTrackingService.stop(context)
                        }
                    },
                    onSignOut = {
                        ArrivalTrackingService.stop(context)
                        authViewModel.signOut()
                    },
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }

        composable(ChegueiDestinations.CONTACTS) {
            ContactsScreen(
                contacts = contacts,
                uiState = contactsUiState,
                isFirebaseConfigured = isFirebaseConfigured,
                onEmailInputChange = contactsViewModel::onEmailInputChange,
                onAddContact = contactsViewModel::addContact,
                onRemoveContact = contactsViewModel::removeContact,
                onBack = { navController.popBackStack() }
            )
        }

        composable(ChegueiDestinations.HISTORY) {
            TripHistoryScreen(
                incomingTrips = incomingTrips,
                outgoingTrips = outgoingTrips,
                savedDestinations = savedDestinations,
                onRepeatOutgoingTrip = { trip ->
                    openNewTripWithPreset(
                        TripDraftPreset(
                            destinationName = trip.destinationName,
                            latitude = trip.destinationLat,
                            longitude = trip.destinationLng,
                            radiusMeters = trip.radiusMeters,
                            recipientUids = trip.recipientUids
                        )
                    )
                },
                onSaveOutgoingTripDestination = { trip ->
                    coroutineScope.launch {
                        container.savedDestinationsRepository.saveDestination(
                            ownerUid = loggedUser.uid,
                            destination = SavedDestination(
                                name = trip.destinationName,
                                latitude = trip.destinationLat,
                                longitude = trip.destinationLng,
                                radiusMeters = trip.radiusMeters,
                                defaultRecipientUids = trip.recipientUids
                            )
                        )
                    }
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(ChegueiDestinations.NEW_TRIP) {
            val newTripViewModel: NewTripViewModel = viewModel(
                key = "new_trip_${loggedUser.uid}_$presetSessionId",
                factory = NewTripViewModel.Factory(
                    currentUser = loggedUser,
                    tripRepository = container.tripRepository,
                    savedDestinationsRepository = container.savedDestinationsRepository,
                    locationSearchService = container.locationSearchService,
                    initialPreset = pendingTripPreset
                )
            )
            val newTripState by newTripViewModel.uiState.collectAsStateWithLifecycle()

            NewTripScreen(
                uiState = newTripState,
                contacts = contacts,
                savedDestinations = savedDestinations,
                recentOutgoingTrips = outgoingTrips,
                onSearchQueryChange = newTripViewModel::onSearchQueryChange,
                onSearchSubmit = newTripViewModel::searchAddress,
                onSelectSuggestion = newTripViewModel::selectSuggestion,
                onSelectSavedDestination = { dest ->
                    newTripViewModel.selectSavedDestination(
                        destination = dest,
                        availableContactUids = contacts.map { it.uid }.toSet()
                    )
                },
                onSaveAndSelectRecentTrip = { trip ->
                    newTripViewModel.saveAndSelectFromRecentTrip(
                        trip = trip,
                        availableContactUids = contacts.map { it.uid }.toSet()
                    )
                },
                onRemoveSavedDestination = newTripViewModel::removeSavedDestination,
                onToggleSaveDestinationOnStart = newTripViewModel::onToggleSaveDestinationOnStart,
                onSaveCurrentDestinationNow = newTripViewModel::saveCurrentDestinationNow,
                onSyncAvailableContacts = newTripViewModel::syncAvailableContacts,
                onMapPointSelected = newTripViewModel::onMapPointSelected,
                onUseCurrentLocation = {
                    newTripViewModel.centerOnCurrentLocation(fillDestinationName = true)
                },
                onDestinationNameChange = newTripViewModel::onDestinationNameChange,
                onRadiusChange = newTripViewModel::onRadiusChange,
                onToggleRecipient = newTripViewModel::toggleRecipient,
                onStartTrip = {
                    coroutineScope.launch {
                        activeTrip?.let { previousActive ->
                            container.tripRepository.cancelTrip(previousActive.id)
                            container.trackingStateHolder.clear(previousActive.id)
                        }
                        newTripViewModel.createAndStartTrip(savedDestinations) { createdTrip ->
                            ArrivalTrackingService.start(context, createdTrip)
                            navController.popBackStack(ChegueiDestinations.HOME, inclusive = false)
                        }
                    }
                },
                onNavigateToContacts = {
                    navController.navigate(ChegueiDestinations.CONTACTS)
                },
                onBack = { navController.popBackStack() }
            )
        }
    }
}
