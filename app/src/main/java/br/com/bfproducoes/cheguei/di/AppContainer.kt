package br.com.bfproducoes.cheguei.di

import android.content.Context
import br.com.bfproducoes.cheguei.data.location.LocationProviderMonitor
import br.com.bfproducoes.cheguei.data.location.LocationSearchService
import br.com.bfproducoes.cheguei.data.location.TrackingStateHolder
import br.com.bfproducoes.cheguei.data.push.PushRelayClient
import br.com.bfproducoes.cheguei.data.repository.AuthRepository
import br.com.bfproducoes.cheguei.data.repository.ContactsRepository
import br.com.bfproducoes.cheguei.data.repository.FirebaseConnectionStatus
import br.com.bfproducoes.cheguei.data.repository.SavedDestinationsRepository
import br.com.bfproducoes.cheguei.data.repository.TripRepository
import br.com.bfproducoes.cheguei.notification.NotifiedTripsStore
import br.com.bfproducoes.cheguei.notification.RecipientArrivalMonitor

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val firebaseStatus = FirebaseConnectionStatus(appContext)
    val notifiedTripsStore = NotifiedTripsStore(appContext)
    val recipientArrivalMonitor = RecipientArrivalMonitor(appContext, notifiedTripsStore)
    val pushRelayClient = PushRelayClient(firebaseStatus.isFirebaseConfigured)
    val authRepository = AuthRepository(firebaseStatus)
    val contactsRepository = ContactsRepository(firebaseStatus)
    val tripRepository = TripRepository(firebaseStatus, pushRelayClient)
    val savedDestinationsRepository = SavedDestinationsRepository(appContext, firebaseStatus)
    val locationSearchService = LocationSearchService(appContext)
    val locationProviderMonitor = LocationProviderMonitor(appContext)
    val trackingStateHolder = TrackingStateHolder()
}
