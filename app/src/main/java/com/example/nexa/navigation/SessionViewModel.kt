package com.example.nexa.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.nexa.core.common.AppContainer
import com.example.nexa.core.common.unwrapFirestoreErrorOrRethrow
import com.example.nexa.core.presence.AggregatedPresence
import com.example.nexa.core.presence.ConnectionState
import com.example.nexa.data.users.ProfileLoadResult
import com.example.nexa.domain.model.BlockRecord
import com.example.nexa.domain.model.ContactRecord
import com.example.nexa.domain.model.PrivateUser
import com.example.nexa.domain.model.PublicUser
import com.example.nexa.domain.model.StatusUpdate
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SessionViewModel(
    private val container: AppContainer,
    val currentUserId: String
) : ViewModel() {

    val publicProfile: StateFlow<ProfileLoadResult> =
        container.userRepository.observeMyPublicProfile(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ProfileLoadResult.Loading)

    val privateProfile: StateFlow<PrivateUser?> =
        container.userRepository.observeMyPrivateProfile(currentUserId)
            .catch { error ->
                unwrapFirestoreErrorOrRethrow(error)
                emit(null)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val blocks: StateFlow<List<BlockRecord>> =
        container.userRepository.observeBlocks(currentUserId)
            .catch { error ->
                unwrapFirestoreErrorOrRethrow(error)
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val contacts: StateFlow<List<ContactRecord>> =
        container.userRepository.observeContacts(currentUserId)
            .catch { error ->
                unwrapFirestoreErrorOrRethrow(error)
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val statuses: StateFlow<List<StatusUpdate>> =
        container.statusRepository.observeStatuses(currentUserId)
            .catch { error ->
                unwrapFirestoreErrorOrRethrow(error)
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val isOnline: StateFlow<Boolean> = container.networkMonitor.onlineFlow
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000L),
            container.networkMonitor.isCurrentlyOnline()
        )

    val connectionState: StateFlow<ConnectionState> = container.presenceCoordinator.connectionState

    private val _userCache = MutableStateFlow<Map<String, PublicUser>>(emptyMap())
    val userCache: StateFlow<Map<String, PublicUser>> = _userCache.asStateFlow()

    private val _peerPresence = MutableStateFlow<Map<String, AggregatedPresence>>(emptyMap())
    val peerPresence: StateFlow<Map<String, AggregatedPresence>> = _peerPresence.asStateFlow()

    private val inFlight = mutableSetOf<String>()
    private val presenceJobs = mutableMapOf<String, Job>()
    var deviceId: String = ""
        private set

    init {
        viewModelScope.launch {
            val devId = container.preferencesRepository.getOrCreateDeviceId()
            deviceId = devId
            container.userRepository.registerDevice(devId, BuildConfig.VERSION_NAME)
            val hide = privateProfile.value?.hideOnlineWhileUsing == true
            container.presenceCoordinator.startSession(
                uid = currentUserId,
                deviceId = devId,
                initiallyOnline = container.networkMonitor.isCurrentlyOnline(),
                hideOnline = hide
            )
        }
        viewModelScope.launch {
            container.networkMonitor.onlineFlow
                .distinctUntilChanged()
                .collect { online ->
                    container.presenceCoordinator.onNetworkChanged(online)
                }
        }
        viewModelScope.launch {
            privateProfile
                .map { it?.hideOnlineWhileUsing == true }
                .distinctUntilChanged()
                .collect { hide ->
                    container.presenceCoordinator.updateHideOnline(hide)
                }
        }
    }

    fun ensureUsersLoaded(uids: Collection<String>) {
        val needed = uids.filter { it.isNotBlank() && it !in _userCache.value && it !in inFlight }.distinct()
        needed.forEach { uid ->
            inFlight.add(uid)
            viewModelScope.launch {
                container.userRepository.getPublicUser(uid).onSuccess { user ->
                    if (user != null) {
                        _userCache.value = _userCache.value + (uid to user)
                    }
                }
                inFlight.remove(uid)
            }
        }
        // Subscribe to real-time multi-device presence for up to 24 active peers.
        val peersToWatch = uids
            .filter { it.isNotBlank() && it != currentUserId }
            .distinct()
            .take(24)
        for (peerUid in peersToWatch) {
            if (peerUid !in presenceJobs) {
                presenceJobs[peerUid] = viewModelScope.launch {
                    container.presenceCoordinator.observePeerPresence(peerUid)
                        .collect { agg ->
                            _peerPresence.value = _peerPresence.value + (peerUid to agg)
                        }
                }
            }
        }
    }

    fun putCachedUser(user: PublicUser) {
        if (user.effectiveUid.isNotBlank()) {
            _userCache.value = _userCache.value + (user.effectiveUid to user)
        }
    }

    suspend fun markOfflineBeforeSignOut() {
        container.presenceCoordinator.markOfflineAndStop()
    }

    override fun onCleared() {
        presenceJobs.values.forEach { it.cancel() }
        presenceJobs.clear()
        super.onCleared()
    }
}
