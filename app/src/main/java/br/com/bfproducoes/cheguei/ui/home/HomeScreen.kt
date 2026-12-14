package br.com.bfproducoes.cheguei.ui.home

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.bfproducoes.cheguei.data.location.ArrivalDetectionEvaluator
import br.com.bfproducoes.cheguei.data.location.LiveTrackingSnapshot
import br.com.bfproducoes.cheguei.data.repository.SavedDestinationsCodec
import br.com.bfproducoes.cheguei.domain.model.ArrivalTrip
import br.com.bfproducoes.cheguei.domain.model.Contact
import br.com.bfproducoes.cheguei.domain.model.SavedDestination
import br.com.bfproducoes.cheguei.domain.model.TripStatus
import br.com.bfproducoes.cheguei.domain.model.UserProfile
import br.com.bfproducoes.cheguei.domain.util.TimeFormatter
import br.com.bfproducoes.cheguei.notification.NotificationHelper
import kotlin.math.roundToInt

private const val RECENT_FEEDBACK_WINDOW_MS = 2L * 60L * 60L * 1_000L // 2 horas

@Composable
fun HomeScreen(
    currentUser: UserProfile,
    contacts: List<Contact>,
    savedDestinations: List<SavedDestination>,
    quickStartingDestinationId: String?,
    quickStartErrorMessage: String?,
    activeTrip: ArrivalTrip?,
    recentOutgoingTrips: List<ArrivalTrip>,
    incomingTrips: List<ArrivalTrip>,
    liveTracking: LiveTrackingSnapshot?,
    isGpsHardwareEnabled: Boolean,
    isFirebaseConfigured: Boolean,
    isPushWorkerConfigured: Boolean,
    onNavigateToNewTrip: () -> Unit,
    onOpenSavedDestination: (SavedDestination) -> Unit,
    onQuickStartSavedDestination: (SavedDestination, List<String>) -> Unit,
    onNavigateToContacts: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onConfirmArrivalNow: (ArrivalTrip) -> Unit,
    onCancelActiveTrip: (ArrivalTrip) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasNotificationPerm by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }
    var hasLocationPerm by remember {
        mutableStateOf(hasAnyLocationPermission(context))
    }
    var pendingQuickStartAfterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationPerm = NotificationHelper.hasNotificationPermission(context)
                hasLocationPerm = hasAnyLocationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPerm = granted
    }

    val locationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            hasAnyLocationPermission(context)
        hasLocationPerm = granted
        if (granted) {
            pendingQuickStartAfterPermission?.invoke()
        }
        pendingQuickStartAfterPermission = null
    }

    // Os 2 últimos trajetos salvos prontos para iniciar com 1 clique
    val quickShortcuts = remember(savedDestinations, contacts, recentOutgoingTrips) {
        SavedDestinationsCodec.buildHomeQuickShortcuts(
            savedDestinations = savedDestinations,
            contacts = contacts,
            recentOutgoingTrips = recentOutgoingTrips,
            maxShortcuts = 2
        )
    }

    val now = System.currentTimeMillis()
    val incomingEnRoute = remember(incomingTrips) {
        incomingTrips.filter { it.status == TripStatus.EN_ROUTE }
    }
    val incomingRecentArrivals = remember(incomingTrips, now) {
        incomingTrips.filter {
            it.status == TripStatus.ARRIVED &&
                (it.arrivedAtMillis ?: it.createdAtMillis) >= (now - RECENT_FEEDBACK_WINDOW_MS)
        }.take(3)
    }
    val latestOwnConfirmedArrival = remember(recentOutgoingTrips, activeTrip, now) {
        if (activeTrip != null) {
            null
        } else {
            recentOutgoingTrips.firstOrNull {
                it.status == TripStatus.ARRIVED &&
                    (it.arrivedAtMillis ?: it.createdAtMillis) >= (now - RECENT_FEEDBACK_WINDOW_MS)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Olá, ${currentUser.displayName}",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = currentUser.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onSignOut) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Logout,
                    contentDescription = "Sair da conta"
                )
            }
        }

        Text(
            text = "Avise automaticamente seus contatos assim que você chegar ao local designado.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (!isGpsHardwareEnabled) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Localização (GPS) desligada",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = "Ligue a localização do aparelho para que o Cheguei detecte sua chegada.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                            }
                        }
                    ) {
                        Text("Ativar")
                    }
                }
            }
        }

        // Painel para QUEM ESPERA: pessoas a caminho ou recém-chegadas
        if (incomingEnRoute.isNotEmpty() || incomingRecentArrivals.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Chegadas para você (Tempo Real)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )

                    incomingEnRoute.forEach { trip ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Navigation,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Column {
                                Text(
                                    text = "Aguardando chegada de ${trip.travelerName}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "Destino: ${trip.destinationName} • saiu ${TimeFormatter.formatSmartTimestamp(trip.createdAtMillis)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }

                    if (incomingEnRoute.isNotEmpty() && incomingRecentArrivals.isNotEmpty()) {
                        HorizontalDivider()
                    }

                    incomingRecentArrivals.forEach { trip ->
                        val arrivedText = TimeFormatter.formatSmartTimestamp(
                            trip.arrivedAtMillis ?: trip.createdAtMillis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Column {
                                Text(
                                    text = "${trip.travelerName} chegou $arrivedText!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "Local: ${trip.destinationName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        // Painel para QUEM ESTÁ EM DESLOCAMENTO ATIVO
        if (activeTrip != null) {
            val matchingSnapshot = liveTracking?.takeIf { it.tripId == activeTrip.id }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Seu trajeto em monitoramento",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = activeTrip.destinationName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Raio: ${activeTrip.radiusMeters.roundToInt()} m • " +
                            "${activeTrip.recipientUids.size} contato(s) aguardando seu alerta",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.GpsFixed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        val telemetryText = if (matchingSnapshot != null) {
                            val distStr = ArrivalDetectionEvaluator.formatDistance(
                                matchingSnapshot.distanceMeters
                            )
                            val accPart = matchingSnapshot.accuracyMeters
                                ?.let { " (precisão ±${it.roundToInt()} m)" }
                                .orEmpty()
                            "Distância atual: $distStr$accPart"
                        } else if (hasLocationPerm) {
                            "Aguardando leitura do GPS..."
                        } else {
                            "Permita o GPS abaixo para monitorar automaticamente"
                        }
                        Text(
                            text = telemetryText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onConfirmArrivalNow(activeTrip) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Já cheguei!")
                        }
                        OutlinedButton(
                            onClick = { onCancelActiveTrip(activeTrip) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Cancelar")
                        }
                    }
                }
            }
        }

        // Confirmação visual para QUEM ACABOU DE CHEGAR
        if (latestOwnConfirmedArrival != null) {
            val arrivedTime = TimeFormatter.formatSmartTimestamp(
                latestOwnConfirmedArrival.arrivedAtMillis
                    ?: latestOwnConfirmedArrival.createdAtMillis
            )
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Chegada confirmada em ${latestOwnConfirmedArrival.destinationName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Registrada $arrivedTime • ${latestOwnConfirmedArrival.recipientUids.size} contato(s) notificado(s).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Atalhos Rápidos — Os 2 últimos trajetos salvos (1 toque para iniciar direto)
        if (quickShortcuts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Atalhos de Trajeto Rápido",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Toque para iniciar imediatamente com destino e contato selecionados",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                quickShortcuts.forEach { shortcut ->
                    val dest = shortcut.destination
                    val isStartingThis = quickStartingDestinationId == dest.id
                    val isAlreadyActive = activeTrip != null &&
                        SavedDestinationsCodec.isSamePlaceSaved(
                            existing = listOf(dest),
                            name = activeTrip.destinationName,
                            lat = activeTrip.destinationLat,
                            lng = activeTrip.destinationLng
                        ) != null &&
                        activeTrip.recipientUids.toSet() == shortcut.recipientUids.toSet()

                    OutlinedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = quickStartingDestinationId == null && !isAlreadyActive
                            ) {
                                if (shortcut.recipientUids.isEmpty()) {
                                    onOpenSavedDestination(dest)
                                } else if (hasLocationPerm) {
                                    onQuickStartSavedDestination(dest, shortcut.recipientUids)
                                } else {
                                    pendingQuickStartAfterPermission = {
                                        onQuickStartSavedDestination(dest, shortcut.recipientUids)
                                    }
                                    locationPermLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                            },
                        border = BorderStroke(
                            width = 1.5.dp,
                            color = if (isAlreadyActive) {
                                MaterialTheme.colorScheme.outlineVariant
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                            }
                        ),
                        colors = CardDefaults.outlinedCardColors(
                            containerColor = if (isAlreadyActive) {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (isAlreadyActive) {
                                    Icons.Default.GpsFixed
                                } else {
                                    Icons.Default.Navigation
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dest.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isAlreadyActive) {
                                        "Em monitoramento agora • ${shortcut.recipientSummary}"
                                    } else if (shortcut.recipientUids.isEmpty()) {
                                        "Raio ${dest.radiusMeters.roundToInt()} m • ${shortcut.recipientSummary}"
                                    } else {
                                        "Avisar: ${shortcut.recipientSummary} • Raio ${dest.radiusMeters.roundToInt()} m"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (isStartingThis) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp
                                )
                            } else if (!isAlreadyActive) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = if (shortcut.recipientUids.isEmpty()) "Abrir" else "Iniciar",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (quickStartErrorMessage != null) {
                    Text(
                        text = quickStartErrorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Button(
            onClick = onNavigateToNewTrip,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.LocationOn, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (activeTrip == null) "Iniciar Novo Trajeto" else "Configurar Outro Trajeto")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onNavigateToContacts,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.People, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Contatos (${contacts.size})")
            }

            OutlinedButton(
                onClick = onNavigateToHistory,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.History, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Histórico")
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Status do Ambiente & Permissões",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                StatusRow(
                    label = if (isFirebaseConfigured) {
                        "Firebase conectado (Auth + Firestore São Paulo)"
                    } else {
                        "Modo Local ativo (sem google-services.json)"
                    },
                    isOk = isFirebaseConfigured
                )

                StatusRow(
                    label = if (isPushWorkerConfigured) {
                        "Push FCM em 2º plano ativo (Worker configurado)"
                    } else {
                        "Alertas em tempo real via Firestore ativos (Worker FCM opcional)"
                    },
                    isOk = true
                )

                StatusRow(
                    label = "Mapa OpenStreetMap ativo (100% gratuito)",
                    isOk = true
                )

                StatusRow(
                    label = if (hasNotificationPerm) {
                        "Permissão de notificações concedida"
                    } else {
                        "Permissão de notificações pendente"
                    },
                    isOk = hasNotificationPerm
                )

                StatusRow(
                    label = if (hasLocationPerm) {
                        "Permissão de localização concedida"
                    } else {
                        "Permissão de localização pendente"
                    },
                    isOk = hasLocationPerm
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!hasNotificationPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(
                            onClick = {
                                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Liberar Push")
                        }
                    }
                    if (!hasLocationPerm) {
                        OutlinedButton(
                            onClick = {
                                locationPermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Liberar GPS")
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = {
                NotificationHelper.showArrivalAlertNotification(
                    context = context,
                    title = "Teste: ${currentUser.displayName} chegou!",
                    body = "Canal de alta prioridade 'Alertas de Chegada' funcionando."
                )
            },
            enabled = hasNotificationPerm,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.NotificationsActive, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Testar Alerta de Chegada Local")
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun StatusRow(label: String, isOk: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (isOk) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            tint = if (isOk) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            }
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

private fun hasAnyLocationPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
}
