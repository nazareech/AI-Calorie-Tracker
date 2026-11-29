package com.nazareech.nutrikey.shared.presentation.friends

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.domain.model.FriendSyncSummary
import com.nazareech.nutrikey.shared.domain.model.FriendWithDailyProgress
import com.nazareech.nutrikey.shared.domain.usecase.FriendSyncUseCase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FriendsUiState(
    val selectedDate: String,
    val myPublicKeyHex: String? = null,
    val myNpub: String? = null,
    val myInviteLink: String? = null,
    val friendsWithProgress: List<FriendWithDailyProgress> = emptyList(),
    val isLoadingIdentity: Boolean = false,
    val isAddingFriend: Boolean = false,
    val isSyncing: Boolean = false,
    val lastSyncSummary: FriendSyncSummary? = null,
    val errorMessage: String? = null,
)

/**
 * Shared SKIE-friendly Friends StateHolder for serverless E2EE Nostr progress sharing (FR-7):
 * manages own QR/invite deep link, adding/removing friends, privacy toggles, and relay sync.
 */
class FriendsViewModel(
    private val friendSyncUseCase: FriendSyncUseCase,
    private val dateTimeProvider: DateTimeProvider,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val initialDate = dateTimeProvider.todayIsoDate()
    private val _uiState = MutableStateFlow(FriendsUiState(selectedDate = initialDate))
    val uiState: StateFlow<FriendsUiState> = _uiState.asStateFlow()

    init {
        observeFriends(initialDate)
        loadIdentity()
    }

    fun loadIdentity(displayNameOverride: String? = null): Job = scope.launch {
        _uiState.update { it.copy(isLoadingIdentity = true, errorMessage = null) }
        val identityResult = friendSyncUseCase.getMyIdentity()
        identityResult.fold(
            onSuccess = { identity ->
                val inviteLink = friendSyncUseCase.createMyInviteLink(displayNameOverride).getOrNull()
                _uiState.update {
                    it.copy(
                        isLoadingIdentity = false,
                        myPublicKeyHex = identity.publicKeyHex,
                        myNpub = identity.npub,
                        myInviteLink = inviteLink,
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isLoadingIdentity = false,
                        errorMessage = err.message ?: "Failed to load friend identity",
                    )
                }
            },
        )
    }

    fun addFriendFromInviteLink(
        inviteUri: String,
        shareExactNumbers: Boolean = true,
    ): Job = scope.launch {
        _uiState.update { it.copy(isAddingFriend = true, errorMessage = null) }
        friendSyncUseCase.addFriendFromInviteLink(
            inviteUri = inviteUri,
            shareExactNumbers = shareExactNumbers,
        ).fold(
            onSuccess = {
                _uiState.update { it.copy(isAddingFriend = false) }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isAddingFriend = false,
                        errorMessage = err.message ?: "Invalid friend invite link",
                    )
                }
            },
        )
    }

    fun addFriendByPublicKey(
        publicKeyOrNpub: String,
        displayName: String,
        shareExactNumbers: Boolean = true,
    ): Job = scope.launch {
        _uiState.update { it.copy(isAddingFriend = true, errorMessage = null) }
        friendSyncUseCase.addFriendByPublicKey(
            publicKeyOrNpub = publicKeyOrNpub,
            displayName = displayName,
            shareExactNumbers = shareExactNumbers,
        ).fold(
            onSuccess = {
                _uiState.update { it.copy(isAddingFriend = false) }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isAddingFriend = false,
                        errorMessage = err.message ?: "Failed to add friend",
                    )
                }
            },
        )
    }

    fun updateFriendPrivacy(
        publicKey: String,
        shareExactNumbers: Boolean,
    ): Job = scope.launch {
        friendSyncUseCase.updateFriendPrivacy(publicKey, shareExactNumbers).onFailure { err ->
            _uiState.update { it.copy(errorMessage = err.message ?: "Failed to update privacy setting") }
        }
    }

    fun removeFriend(publicKey: String): Job = scope.launch {
        friendSyncUseCase.removeFriend(publicKey).onFailure { err ->
            _uiState.update { it.copy(errorMessage = err.message ?: "Failed to remove friend") }
        }
    }

    fun syncNow(): Job = scope.launch {
        if (_uiState.value.isSyncing) return@launch
        val date = _uiState.value.selectedDate
        _uiState.update { it.copy(isSyncing = true, errorMessage = null) }
        friendSyncUseCase.syncAll(date = date).fold(
            onSuccess = { summary ->
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        lastSyncSummary = summary,
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        errorMessage = err.message ?: "Friend synchronization failed",
                    )
                }
            },
        )
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clear() {
        scope.cancel()
    }

    private fun observeFriends(date: String) {
        scope.launch {
            friendSyncUseCase.observeFriendsWithProgress(date).collect { list ->
                _uiState.update { it.copy(friendsWithProgress = list) }
            }
        }
    }
}
