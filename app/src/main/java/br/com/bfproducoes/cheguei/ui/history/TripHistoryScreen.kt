package br.com.bfproducoes.cheguei.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.com.bfproducoes.cheguei.data.repository.SavedDestinationsCodec
import br.com.bfproducoes.cheguei.domain.model.ArrivalTrip
import br.com.bfproducoes.cheguei.domain.model.SavedDestination
import br.com.bfproducoes.cheguei.domain.model.TripStatus
import br.com.bfproducoes.cheguei.domain.util.TimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripHistoryScreen(
    incomingTrips: List<ArrivalTrip>,
    outgoingTrips: List<ArrivalTrip>,
    savedDestinations: List<SavedDestination>,
    onRepeatOutgoingTrip: (ArrivalTrip) -> Unit,
    onSaveOutgoingTripDestination: (ArrivalTrip) -> Unit,
    onBack: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Acompanhamento e Histórico") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Voltar"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Recebidas (${incomingTrips.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Minhas Chegadas (${outgoingTrips.size})") }
                )
            }

            val displayedTrips = if (selectedTab == 0) incomingTrips else outgoingTrips
            val isIncomingTab = selectedTab == 0

            if (displayedTrips.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.outline
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (isIncomingTab) {
                                "Nenhum alerta recebido ainda.\nQuando seus contatos iniciarem um trajeto ou chegarem ao destino para você, eles aparecerão aqui em tempo real."
                            } else {
                                "Você ainda não realizou nenhum trajeto.\nToque em 'Iniciar Novo Trajeto' na tela inicial para avisar seus contatos quando chegar."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(displayedTrips, key = { it.id }) { trip ->
                        val isAlreadySaved = remember(savedDestinations, trip) {
                            !isIncomingTab && SavedDestinationsCodec.isSamePlaceSaved(
                                existing = savedDestinations,
                                name = trip.destinationName,
                                lat = trip.destinationLat,
                                lng = trip.destinationLng
                            ) != null
                        }
                        TripHistoryCard(
                            trip = trip,
                            isIncoming = isIncomingTab,
                            isDestinationSaved = isAlreadySaved,
                            onRepeatTrip = { onRepeatOutgoingTrip(trip) },
                            onSaveDestination = { onSaveOutgoingTripDestination(trip) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TripHistoryCard(
    trip: ArrivalTrip,
    isIncoming: Boolean,
    isDestinationSaved: Boolean,
    onRepeatTrip: () -> Unit,
    onSaveDestination: () -> Unit
) {
    val isHighlighted = trip.status == TripStatus.EN_ROUTE

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val (icon, tint) = when (trip.status) {
                    TripStatus.ARRIVED -> Icons.Default.CheckCircle to MaterialTheme.colorScheme.primary
                    TripStatus.EN_ROUTE -> Icons.Default.Navigation to MaterialTheme.colorScheme.tertiary
                    TripStatus.CANCELLED -> Icons.Default.Cancel to MaterialTheme.colorScheme.outline
                }

                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(32.dp)
                )

                Spacer(Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    val headline = if (isIncoming) {
                        "${trip.travelerName} → ${trip.destinationName}"
                    } else {
                        trip.destinationName
                    }

                    Text(
                        text = headline,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Spacer(Modifier.height(2.dp))

                    val statusDescription = when (trip.status) {
                        TripStatus.EN_ROUTE -> {
                            val started = TimeFormatter.formatSmartTimestamp(trip.createdAtMillis)
                            if (isIncoming) {
                                "Aguardando chegada (saiu $started)"
                            } else {
                                "Em deslocamento (iniciado $started)"
                            }
                        }

                        TripStatus.ARRIVED -> {
                            val arrived = TimeFormatter.formatSmartTimestamp(
                                trip.arrivedAtMillis ?: trip.createdAtMillis
                            )
                            if (isIncoming) {
                                "Chegou $arrived!"
                            } else {
                                "Chegada confirmada $arrived • ${trip.recipientUids.size} contato(s) notificado(s)"
                            }
                        }

                        TripStatus.CANCELLED -> {
                            val created = TimeFormatter.formatSmartTimestamp(trip.createdAtMillis)
                            "Trajeto cancelado ($created)"
                        }
                    }

                    Text(
                        text = statusDescription,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (trip.status == TripStatus.ARRIVED) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            if (!isIncoming) {
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onSaveDestination,
                        enabled = !isDestinationSaved
                    ) {
                        Icon(
                            imageVector = if (isDestinationSaved) {
                                Icons.Default.BookmarkAdded
                            } else {
                                Icons.Default.BookmarkAdd
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isDestinationSaved) "Destino salvo" else "Salvar destino")
                    }

                    OutlinedButton(onClick = onRepeatTrip) {
                        Icon(
                            imageVector = Icons.Default.Replay,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Repetir trajeto")
                    }
                }
            }
        }
    }

    if (isHighlighted) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            content()
        }
    } else {
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}
