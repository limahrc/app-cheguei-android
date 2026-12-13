package br.com.bfproducoes.cheguei.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import br.com.bfproducoes.cheguei.di.AppContainer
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

    NavHost(
        navController = navController,
        startDestination = ChegueiDestinations.HOME
    ) {
        composable(ChegueiDestinations.HOME) {
            Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                HomeScreen(
                    currentUser = loggedUser,
                    contactsCount = contacts.size,
                    activeTrip = activeTrip,
                    recentOutgoingTrips = outgoingTrips,
                    incomingTrips = incomingTrips,
                    liveTracking = liveTracking,
                    isGpsHardwareEnabled = isGpsHardwareEnabled,
                    isFirebaseConfigured = isFirebaseConfigured,
                    isPushWorkerConfigured = container.pushRelayClient.isWorkerConfigured,
                    onNavigateToNewTrip = { navController.navigate(ChegueiDestinations.NEW_TRIP) },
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
                onBack = { navController.popBackStack() }
            )
        }

        composable(ChegueiDestinations.NEW_TRIP) {
            val newTripViewModel: NewTripViewModel = viewModel(
                key = "new_trip_${loggedUser.uid}",
                factory = NewTripViewModel.Factory(
                    currentUser = loggedUser,
                    tripRepository = container.tripRepository,
                    locationSearchService = container.locationSearchService
                )
            )
            val newTripState by newTripViewModel.uiState.collectAsStateWithLifecycle()

            NewTripScreen(
                uiState = newTripState,
                contacts = contacts,
                onSearchQueryChange = newTripViewModel::onSearchQueryChange,
                onSearchSubmit = newTripViewModel::searchAddress,
                onSelectSuggestion = newTripViewModel::selectSuggestion,
                onMapPointSelected = newTripViewModel::onMapPointSelected,
                onUseCurrentLocation = {
                    newTripViewModel.centerOnCurrentLocation(fillDestinationName = true)
                },
                onDestinationNameChange = newTripViewModel::onDestinationNameChange,
                onRadiusChange = newTripViewModel::onRadiusChange,
                onToggleRecipient = newTripViewModel::toggleRecipient,
                onStartTrip = {
                    newTripViewModel.createAndStartTrip { createdTrip ->
                        ArrivalTrackingService.start(context, createdTrip)
                        navController.popBackStack(ChegueiDestinations.HOME, inclusive = false)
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
