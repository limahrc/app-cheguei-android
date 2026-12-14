package br.com.bfproducoes.cheguei.ui.trip

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.bfproducoes.cheguei.data.location.PlaceSuggestion
import br.com.bfproducoes.cheguei.data.repository.SavedDestinationsCodec
import br.com.bfproducoes.cheguei.domain.model.ArrivalTrip
import br.com.bfproducoes.cheguei.domain.model.Contact
import br.com.bfproducoes.cheguei.domain.model.SavedDestination
import br.com.bfproducoes.cheguei.notification.NotificationHelper
import java.util.Locale
import kotlin.math.roundToInt

private const val COLLAPSED_SAVED_LIMIT = 4

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewTripScreen(
    uiState: NewTripUiState,
    contacts: List<Contact>,
    savedDestinations: List<SavedDestination>,
    recentOutgoingTrips: List<ArrivalTrip>,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onSelectSuggestion: (PlaceSuggestion) -> Unit,
    onSelectSavedDestination: (SavedDestination) -> Unit,
    onSaveAndSelectRecentTrip: (ArrivalTrip) -> Unit,
    onRemoveSavedDestination: (String) -> Unit,
    onToggleSaveDestinationOnStart: (Boolean) -> Unit,
    onSaveCurrentDestinationNow: () -> Unit,
    onSyncAvailableContacts: (Set<String>) -> Unit,
    onMapPointSelected: (Double, Double) -> Unit,
    onUseCurrentLocation: () -> Unit,
    onDestinationNameChange: (String) -> Unit,
    onRadiusChange: (Float) -> Unit,
    onToggleRecipient: (String) -> Unit,
    onStartTrip: () -> Unit,
    onNavigateToContacts: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasLocationPerm by remember { mutableStateOf(hasAnyLocationPermission(context)) }
    var hasNotificationPerm by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }
    var destinationPendingDelete by remember { mutableStateOf<SavedDestination?>(null) }
    var showAllSavedDestinations by remember { mutableStateOf(false) }

    val contactsByUid = remember(contacts) { contacts.associateBy { it.uid } }
    val availableContactUids = remember(contacts) { contacts.map { it.uid }.toSet() }
    LaunchedEffect(availableContactUids) {
        if (availableContactUids.isNotEmpty()) {
            onSyncAvailableContacts(availableContactUids)
        }
    }

    val matchingSavedDestination = remember(
        savedDestinations,
        uiState.selectedSavedDestinationId,
        uiState.destinationName,
        uiState.selectedLat,
        uiState.selectedLng
    ) {
        savedDestinations.firstOrNull { it.id == uiState.selectedSavedDestinationId }
            ?: SavedDestinationsCodec.isSamePlaceSaved(
                existing = savedDestinations,
                name = uiState.destinationName,
                lat = uiState.selectedLat,
                lng = uiState.selectedLng
            )
    }

    // Destinos recentes do histórico que ainda não estão salvos, permitindo salvar/selecionar com 1 toque
    val unsavedRecentTrips = remember(recentOutgoingTrips, savedDestinations) {
        recentOutgoingTrips
            .filter { it.destinationName.isNotBlank() }
            .distinctBy { it.destinationName.trim().lowercase() }
            .filter { trip ->
                SavedDestinationsCodec.isSamePlaceSaved(
                    existing = savedDestinations,
                    name = trip.destinationName,
                    lat = trip.destinationLat,
                    lng = trip.destinationLng
                ) == null
            }
            .take(4)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasLocationPerm = hasAnyLocationPermission(context)
                hasNotificationPerm = NotificationHelper.hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var showPermissionRationaleDialog by remember { mutableStateOf(false) }
    var pendingActionAfterLocation by remember { mutableStateOf<(() -> Unit)?>(null) }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val locGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            hasAnyLocationPermission(context)
        hasLocationPerm = locGranted
        hasNotificationPerm = NotificationHelper.hasNotificationPermission(context)

        if (locGranted) {
            pendingActionAfterLocation?.invoke()
        }
        pendingActionAfterLocation = null
    }

    fun requestPermissionsWithRationale(onGranted: () -> Unit) {
        if (hasLocationPerm && hasNotificationPerm) {
            onGranted()
        } else {
            pendingActionAfterLocation = onGranted
            showPermissionRationaleDialog = true
        }
    }

    destinationPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { destinationPendingDelete = null },
            title = { Text("Remover destino salvo?") },
            text = {
                Text("Deseja remover \"${target.name}\" da sua lista de locais salvos?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemoveSavedDestination(target.id)
                        destinationPendingDelete = null
                    }
                ) {
                    Text("Remover")
                }
            },
            dismissButton = {
                TextButton(onClick = { destinationPendingDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showPermissionRationaleDialog) {
        AlertDialog(
            onDismissRequest = {
                showPermissionRationaleDialog = false
                pendingActionAfterLocation = null
            },
            title = { Text("Permissões para monitorar sua chegada") },
            text = {
                Text(
                    "Para detectar automaticamente quando você entrar no raio do local designado, " +
                        "o Cheguei precisa acessar sua localização precisa durante o trajeto e exibir " +
                        "a notificação ativa de monitoramento."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPermissionRationaleDialog = false
                        val permsToAsk = buildList {
                            if (!hasLocationPerm) {
                                add(Manifest.permission.ACCESS_FINE_LOCATION)
                                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                            }
                            if (!hasNotificationPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        if (permsToAsk.isEmpty()) {
                            pendingActionAfterLocation?.invoke()
                            pendingActionAfterLocation = null
                        } else {
                            permissionsLauncher.launch(permsToAsk.toTypedArray())
                        }
                    }
                ) {
                    Text("Continuar e permitir")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showPermissionRationaleDialog = false
                        pendingActionAfterLocation = null
                    }
                ) {
                    Text("Agora não")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Novo Trajeto") },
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!hasLocationPerm || !hasNotificationPerm) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Permissões recomendadas",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Ative o GPS e as notificações para rastrear sua chegada com precisão.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                requestPermissionsWithRationale {
                                    if (uiState.selectedSavedDestinationId == null &&
                                        uiState.destinationName.isBlank()
                                    ) {
                                        onUseCurrentLocation()
                                    }
                                }
                            }
                        ) {
                            Text("Ativar")
                        }
                    }
                }
            }

            // 1. Escolha do Local Designado (Seleção Rápida de Salvos + Busca)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "1. Escolha o local designado",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                // Painel sempre visível de Seleção Rápida de Locais Salvos
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bookmark,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = if (savedDestinations.isEmpty()) {
                                        "Locais salvos (seleção rápida)"
                                    } else {
                                        "Locais salvos (${savedDestinations.size})"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (savedDestinations.size > COLLAPSED_SAVED_LIMIT) {
                                TextButton(
                                    onClick = { showAllSavedDestinations = !showAllSavedDestinations }
                                ) {
                                    Text(
                                        if (showAllSavedDestinations) {
                                            "Mostrar menos"
                                        } else {
                                            "Ver todos (${savedDestinations.size})"
                                        }
                                    )
                                }
                            }
                        }

                        if (savedDestinations.isEmpty()) {
                            Text(
                                text = "Nenhum local salvo ainda. Defina o endereço abaixo e toque em \"Salvar agora\" para que ele apareça aqui como opção rápida.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "Toque em um local salvo para preencher destino, raio e contatos sem mexer no mapa:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            val visibleDestinations = if (showAllSavedDestinations) {
                                savedDestinations
                            } else {
                                savedDestinations.take(COLLAPSED_SAVED_LIMIT)
                            }

                            visibleDestinations.forEach { dest ->
                                val isSelected = matchingSavedDestination?.id == dest.id
                                val savedContactNames = remember(dest, contactsByUid) {
                                    dest.defaultRecipientUids
                                        .mapNotNull { contactsByUid[it]?.displayName }
                                }
                                val subtitleText = buildString {
                                    append("Raio ${dest.radiusMeters.roundToInt()} m")
                                    if (savedContactNames.isNotEmpty()) {
                                        append(" • ")
                                        append(
                                            if (savedContactNames.size <= 2) {
                                                savedContactNames.joinToString(", ")
                                            } else {
                                                "${savedContactNames.first()} +${savedContactNames.size - 1}"
                                            }
                                        )
                                    }
                                }

                                OutlinedCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            focusManager.clearFocus()
                                            onSelectSavedDestination(dest)
                                        },
                                    border = if (isSelected) {
                                        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                    } else {
                                        CardDefaults.outlinedCardBorder()
                                    },
                                    colors = CardDefaults.outlinedCardColors(
                                        containerColor = if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        }
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isSelected) {
                                                Icons.Default.CheckCircle
                                            } else {
                                                Icons.Default.Place
                                            },
                                            contentDescription = null,
                                            tint = if (isSelected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                            modifier = Modifier.size(22.dp)
                                        )

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = dest.name,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (isSelected) {
                                                    "Selecionado • $subtitleText"
                                                } else {
                                                    subtitleText
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        IconButton(
                                            onClick = { destinationPendingDelete = dest },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteOutline,
                                                contentDescription = "Remover ${dest.name}",
                                                tint = if (isSelected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.outline
                                                },
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Atalho extra: importar/salvar com 1 toque destinos já usados em trajetos anteriores
                        if (unsavedRecentTrips.isNotEmpty()) {
                            HorizontalDivider()
                            Text(
                                text = "Usados recentemente (toque para salvar e selecionar):",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                unsavedRecentTrips.forEach { trip ->
                                    AssistChip(
                                        onClick = {
                                            focusManager.clearFocus()
                                            onSaveAndSelectRecentTrip(trip)
                                        },
                                        label = { Text(trip.destinationName) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.History,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Busca de Endereço Novo
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = onSearchQueryChange,
                        label = { Text("Ou busque rua, bairro ou estabelecimento") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                onSearchSubmit()
                            }
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            onSearchSubmit()
                        },
                        enabled = !uiState.isSearching && uiState.searchQuery.trim().length >= 3
                    ) {
                        if (uiState.isSearching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Default.Search, contentDescription = "Buscar endereço")
                        }
                    }
                }

                if (uiState.suggestions.isNotEmpty()) {
                    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            uiState.suggestions.forEachIndexed { index, item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            focusManager.clearFocus()
                                            onSelectSuggestion(item)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Place,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (index < uiState.suggestions.lastIndex) {
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            }

            // Mapa OpenStreetMap Interativo
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(RoundedCornerShape(16.dp))
                ) {
                    OsmMapPicker(
                        selectedLat = uiState.selectedLat,
                        selectedLng = uiState.selectedLng,
                        radiusMeters = uiState.radiusMeters,
                        cameraRecenterKey = uiState.cameraRecenterKey,
                        destinationTitle = uiState.destinationName,
                        onPointSelected = onMapPointSelected,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "Toque no mapa para ajustar (%.5f, %.5f)",
                            uiState.selectedLat,
                            uiState.selectedLng
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )

                    TextButton(
                        onClick = {
                            if (hasLocationPerm) {
                                onUseCurrentLocation()
                            } else {
                                requestPermissionsWithRationale {
                                    onUseCurrentLocation()
                                }
                            }
                        },
                        enabled = !uiState.isLocatingCurrentPosition
                    ) {
                        if (uiState.isLocatingCurrentPosition) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.MyLocation,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Meu GPS")
                    }
                }

                OutlinedTextField(
                    value = uiState.destinationName,
                    onValueChange = onDestinationNameChange,
                    label = { Text("Nome do local (ex: Casa, Escritório, Escola)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Ações para Salvar Destino
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(enabled = matchingSavedDestination == null) {
                                        onToggleSaveDestinationOnStart(!uiState.saveDestinationOnStart)
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = uiState.saveDestinationOnStart || matchingSavedDestination != null,
                                    onCheckedChange = { checked ->
                                        onToggleSaveDestinationOnStart(checked)
                                    },
                                    enabled = matchingSavedDestination == null
                                )
                                Text(
                                    text = if (matchingSavedDestination != null) {
                                        "Local salvo (será atualizado ao iniciar)"
                                    } else {
                                        "Salvar destino ao iniciar trajeto"
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }

                            TextButton(
                                onClick = {
                                    focusManager.clearFocus()
                                    onSaveCurrentDestinationNow()
                                },
                                enabled = !uiState.isSavingDestination && uiState.destinationName.isNotBlank()
                            ) {
                                if (uiState.isSavingDestination) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (matchingSavedDestination != null) {
                                            Icons.Default.BookmarkAdded
                                        } else {
                                            Icons.Default.BookmarkAdd
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                Text(if (matchingSavedDestination != null) "Atualizar" else "Salvar agora")
                            }
                        }

                        if (uiState.infoMessage != null) {
                            Text(
                                text = uiState.infoMessage,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // 2. Raio de Chegada
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "2. Raio de detecção de chegada",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${uiState.radiusMeters.roundToInt()} m",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = uiState.radiusMeters,
                        onValueChange = onRadiusChange,
                        valueRange = 50f..500f,
                        steps = 44
                    )
                    Text(
                        text = "Recomendado: 100 m a 150 m para compensar variações naturais do GPS em áreas urbanas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 3. Seleção de Contatos que estão esperando
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "3. Quem está esperando você?",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = onNavigateToContacts) {
                        Icon(
                            imageVector = Icons.Default.PersonAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Gerenciar")
                    }
                }

                if (contacts.isEmpty()) {
                    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Você ainda não possui contatos cadastrados para notificar.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            OutlinedButton(onClick = onNavigateToContacts) {
                                Text("Adicionar meu primeiro contato")
                            }
                        }
                    }
                } else {
                    contacts.forEach { contact ->
                        val isSelected = contact.uid in uiState.selectedRecipientUids
                        OutlinedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleRecipient(contact.uid) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { onToggleRecipient(contact.uid) }
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = contact.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = contact.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (uiState.errorMessage != null) {
                Text(
                    text = uiState.errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Button(
                onClick = {
                    if (hasLocationPerm) {
                        onStartTrip()
                    } else {
                        requestPermissionsWithRationale {
                            onStartTrip()
                        }
                    }
                },
                enabled = !uiState.isCreatingTrip &&
                    uiState.destinationName.isNotBlank() &&
                    uiState.selectedRecipientUids.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (uiState.isCreatingTrip) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Default.Navigation, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Iniciar Trajeto (${uiState.selectedRecipientUids.size} contato(s))")
                }
            }

            Spacer(Modifier.height(16.dp))
        }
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
