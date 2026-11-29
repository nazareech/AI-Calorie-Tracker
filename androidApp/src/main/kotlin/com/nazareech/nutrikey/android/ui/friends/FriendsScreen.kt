package com.nazareech.nutrikey.android.ui.friends

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nazareech.nutrikey.android.R
import com.nazareech.nutrikey.android.ui.addmeal.BarcodeScannerView
import com.nazareech.nutrikey.android.ui.addmeal.ScannerMode
import com.nazareech.nutrikey.android.ui.common.QrCodeCanvas
import com.nazareech.nutrikey.android.ui.common.rememberKmpViewModel
import com.nazareech.nutrikey.android.ui.theme.NutriKeyThemeExtras
import com.nazareech.nutrikey.shared.domain.model.Friend
import com.nazareech.nutrikey.shared.domain.model.FriendSyncSummary
import com.nazareech.nutrikey.shared.domain.model.FriendWithDailyProgress
import com.nazareech.nutrikey.shared.presentation.friends.FriendsViewModel
import com.nazareech.nutrikey.shared.presentation.navigation.AppDeepLink
import kotlinx.coroutines.launch
import org.koin.compose.getKoin
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsScreen(
    pendingInvite: AppDeepLink.FriendInvite? = null,
    onPendingInviteHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val koin = getKoin()
    val viewModel = rememberKmpViewModel(
        create = { koin.get<FriendsViewModel>() },
        onClear = { it.clear() },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var isQrScannerOpen by rememberSaveable { mutableStateOf(false) }
    var cameraPermissionDenied by rememberSaveable { mutableStateOf(false) }
    var inviteInput by rememberSaveable { mutableStateOf("") }
    var friendNameInput by rememberSaveable { mutableStateOf("") }
    var receivedInviteBannerName by rememberSaveable { mutableStateOf<String?>(null) }
    var friendPendingRemoval by remember { mutableStateOf<Friend?>(null) }

    val copiedMessage = stringResource(R.string.friends_npub_copied)
    val shareSubject = stringResource(R.string.friends_share_invite_subject)

    LaunchedEffect(pendingInvite) {
        val invite = pendingInvite ?: return@LaunchedEffect
        viewModel.addFriendByPublicKey(
            publicKeyOrNpub = invite.publicKeyHex,
            displayName = invite.displayName,
        )
        receivedInviteBannerName = invite.displayName
        onPendingInviteHandled()
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraPermissionDenied = !granted
        isQrScannerOpen = granted
    }

    val toggleQrScanner: () -> Unit = {
        if (isQrScannerOpen) {
            isQrScannerOpen = false
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                cameraPermissionDenied = false
                isQrScannerOpen = true
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    friendPendingRemoval?.let { friend ->
        AlertDialog(
            onDismissRequest = { friendPendingRemoval = null },
            title = { Text(stringResource(R.string.friends_remove_title)) },
            text = { Text(stringResource(R.string.friends_remove_body, friend.displayName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeFriend(friend.publicKey)
                        friendPendingRemoval = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { friendPendingRemoval = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = { Text(stringResource(R.string.friends_title)) },
                actions = {
                    IconButton(
                        onClick = { viewModel.syncNow() },
                        enabled = !state.isSyncing,
                    ) {
                        if (state.isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = stringResource(R.string.friends_sync_now),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "subtitle") {
                Text(
                    text = stringResource(R.string.friends_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            receivedInviteBannerName?.let { invitedName ->
                item(key = "invite_received_banner") {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.friends_invite_added_banner, invitedName),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { receivedInviteBannerName = null }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_cancel),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                item(key = "friends_error") {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = state.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = viewModel::clearError) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_cancel),
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }
            }

            state.lastSyncSummary?.let { summary ->
                item(key = "sync_summary") {
                    SyncSummaryPill(summary = summary)
                }
            }

            item(key = "my_qr_card") {
                MyIdentityQrCard(
                    myNpub = state.myNpub,
                    myInviteLink = state.myInviteLink,
                    isLoading = state.isLoadingIdentity,
                    onCopyNpub = { npub ->
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("NutriKey npub", npub))
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(copiedMessage)
                        }
                    },
                    onShareInvite = { inviteLink ->
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, shareSubject)
                            putExtra(Intent.EXTRA_TEXT, inviteLink)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, shareSubject))
                    },
                )
            }

            item(key = "add_friend_card") {
                AddFriendCard(
                    inviteInput = inviteInput,
                    friendNameInput = friendNameInput,
                    isScannerOpen = isQrScannerOpen,
                    cameraPermissionDenied = cameraPermissionDenied,
                    isAdding = state.isAddingFriend,
                    onToggleScanner = toggleQrScanner,
                    onQrDetected = { raw ->
                        isQrScannerOpen = false
                        val trimmed = raw.trim()
                        if (trimmed.startsWith("nutrikey://", ignoreCase = true)) {
                            viewModel.addFriendFromInviteLink(trimmed)
                        } else {
                            inviteInput = trimmed
                        }
                    },
                    onInviteInputChange = { inviteInput = it },
                    onFriendNameChange = { friendNameInput = it },
                    onAddFriendClick = {
                        val trimmed = inviteInput.trim()
                        if (trimmed.startsWith("nutrikey://", ignoreCase = true)) {
                            viewModel.addFriendFromInviteLink(trimmed)
                        } else {
                            viewModel.addFriendByPublicKey(
                                publicKeyOrNpub = trimmed,
                                displayName = friendNameInput.trim(),
                            )
                        }
                        inviteInput = ""
                        friendNameInput = ""
                    },
                )
            }

            item(key = "friends_list_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.friends_list_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    FilledTonalButton(
                        onClick = { viewModel.syncNow() },
                        enabled = !state.isSyncing && state.friendsWithProgress.isNotEmpty(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.friends_sync_now))
                    }
                }
            }

            if (state.friendsWithProgress.isEmpty()) {
                item(key = "friends_empty") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.friends_list_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp),
                        )
                    }
                }
            } else {
                items(
                    items = state.friendsWithProgress,
                    key = { it.friend.publicKey },
                ) { item ->
                    FriendProgressCard(
                        item = item,
                        onToggleShareExact = { enabled ->
                            viewModel.updateFriendPrivacy(item.friend.publicKey, enabled)
                        },
                        onRemoveClick = { friendPendingRemoval = item.friend },
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncSummaryPill(summary: FriendSyncSummary) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(
                R.string.friends_sync_summary,
                summary.publishedFriendsCount,
                summary.fetchedUpdatesCount,
            ),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun MyIdentityQrCard(
    myNpub: String?,
    myInviteLink: String?,
    isLoading: Boolean,
    onCopyNpub: (String) -> Unit,
    onShareInvite: (String) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.friends_my_qr_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth(),
            )

            if (isLoading && myInviteLink == null) {
                CircularProgressIndicator(modifier = Modifier.padding(24.dp))
            } else if (!myInviteLink.isNullOrBlank()) {
                QrCodeCanvas(
                    content = myInviteLink,
                    modifier = Modifier.size(196.dp),
                )
            }

            if (!myNpub.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = myNpub,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { myNpub?.let(onCopyNpub) },
                    enabled = !myNpub.isNullOrBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_copy))
                }
                Button(
                    onClick = { myInviteLink?.let(onShareInvite) },
                    enabled = !myInviteLink.isNullOrBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_share))
                }
            }
        }
    }
}

@Composable
private fun AddFriendCard(
    inviteInput: String,
    friendNameInput: String,
    isScannerOpen: Boolean,
    cameraPermissionDenied: Boolean,
    isAdding: Boolean,
    onToggleScanner: () -> Unit,
    onQrDetected: (String) -> Unit,
    onInviteInputChange: (String) -> Unit,
    onFriendNameChange: (String) -> Unit,
    onAddFriendClick: () -> Unit,
) {
    val isInviteUri = inviteInput.trim().startsWith("nutrikey://", ignoreCase = true)
    val canAdd = inviteInput.trim().isNotEmpty() &&
        (isInviteUri || friendNameInput.trim().isNotEmpty()) &&
        !isAdding

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.friends_add_section_title),
                style = MaterialTheme.typography.titleMedium,
            )

            FilledTonalButton(
                onClick = onToggleScanner,
                enabled = !isAdding,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCodeScanner,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isScannerOpen) {
                        stringResource(R.string.friends_scan_qr_stop)
                    } else {
                        stringResource(R.string.friends_scan_qr_start)
                    },
                )
            }

            if (cameraPermissionDenied) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.friends_qr_camera_permission),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        TextButton(onClick = onToggleScanner) {
                            Text(stringResource(R.string.add_meal_barcode_grant_camera))
                        }
                    }
                }
            }

            if (isScannerOpen) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.friends_scan_qr_caption),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BarcodeScannerView(
                        onBarcodeDetected = onQrDetected,
                        mode = ScannerMode.QR_CODE,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                }
            }

            OutlinedTextField(
                value = inviteInput,
                onValueChange = onInviteInputChange,
                label = { Text(stringResource(R.string.friends_invite_input_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (inviteInput.isNotBlank() && !isInviteUri) {
                OutlinedTextField(
                    value = friendNameInput,
                    onValueChange = onFriendNameChange,
                    label = { Text(stringResource(R.string.friends_name_input_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Button(
                onClick = onAddFriendClick,
                enabled = canAdd,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (isAdding) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.GroupAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.friends_add_button))
                }
            }
        }
    }
}

@Composable
private fun FriendProgressCard(
    item: FriendWithDailyProgress,
    onToggleShareExact: (Boolean) -> Unit,
    onRemoveClick: () -> Unit,
) {
    val semantic = NutriKeyThemeExtras.semanticColors
    val friend = item.friend
    val progress = item.progress

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = friend.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (progress != null && progress.streakDays > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocalFireDepartment,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = stringResource(R.string.friends_streak_badge, progress.streakDays),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = onRemoveClick) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (progress == null) {
                Text(
                    text = stringResource(R.string.friends_no_progress_yet),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FriendMetricChip(
                        text = stringResource(
                            R.string.friends_calories_pct,
                            progress.caloriesPercent.roundToInt(),
                        ),
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    FriendMetricChip(
                        text = stringResource(
                            R.string.friends_protein_pct,
                            progress.proteinPercent.roundToInt(),
                        ),
                        accent = semantic.protein,
                        modifier = Modifier.weight(1f),
                    )
                    FriendMetricChip(
                        text = stringResource(
                            R.string.friends_water_pct,
                            progress.waterPercent.roundToInt(),
                        ),
                        accent = semantic.water,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.DirectionsWalk,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.dashboard_steps_value, progress.stepsCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val consumed = progress.caloriesConsumed
                    val target = progress.calorieTarget
                    if (consumed != null && target != null) {
                        Text(
                            text = stringResource(
                                R.string.dashboard_calories_eaten_of,
                                consumed,
                                target,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.friends_share_exact_toggle),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = friend.shareExactNumbers,
                    onCheckedChange = onToggleShareExact,
                )
            }
        }
    }
}

@Composable
private fun FriendMetricChip(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
        )
    }
}
