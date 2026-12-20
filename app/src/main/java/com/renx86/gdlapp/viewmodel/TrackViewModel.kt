package com.renx86.gdlapp.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.renx86.gdlapp.data.CreatorCheckState
import com.renx86.gdlapp.data.CreatorTrackingRepository
import com.renx86.gdlapp.data.db.TrackedCreatorEntity
import com.renx86.gdlapp.data.db.TrackedCreatorWithCounts
import com.renx86.gdlapp.util.CreatorUrlResolver
import com.renx86.gdlapp.util.ResolvedCreator
import com.renx86.gdlapp.util.SupportedPlatform
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TrackViewModel @Inject constructor(
    private val repository: CreatorTrackingRepository
) : ViewModel() {

    val trackedCreators: StateFlow<List<TrackedCreatorWithCounts>> = repository.observeTrackedCreators()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val suggestedCreators: StateFlow<List<TrackedCreatorEntity>> = repository.observeSuggestedCreators()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val totalUnreadCount: StateFlow<Int> = repository.observeTotalUnreadCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val checkState: StateFlow<CreatorCheckState> = repository.checkState

    fun addFromUrl(rawUrl: String, checkImmediately: Boolean, onResult: (Boolean, String) -> Unit) {
        val resolved = CreatorUrlResolver.resolveFromUrl(rawUrl)
        if (resolved == null) {
            onResult(false, "Enter a valid creator profile URL")
            return
        }
        addResolved(resolved, checkImmediately, onResult)
    }

    fun addFromPlatformHandle(
        platform: SupportedPlatform,
        rawHandle: String,
        checkImmediately: Boolean,
        onResult: (Boolean, String) -> Unit
    ) {
        val resolved = CreatorUrlResolver.buildProfileUrl(platform, rawHandle)
        if (resolved == null) {
            val hint = if (platform == SupportedPlatform.PIXIV) "Enter a numeric Pixiv user ID" else "Enter a valid handle without spaces"
            onResult(false, hint)
            return
        }
        addResolved(resolved, checkImmediately, onResult)
    }

    fun trackFromHistoryUrl(url: String, onResult: (Boolean, String) -> Unit) {
        val resolved = CreatorUrlResolver.resolveKnownCreatorFromUrl(url)
        if (resolved == null) {
            onResult(false, "Could not detect a creator profile from this URL")
            return
        }
        addResolved(resolved, checkImmediately = false, onResult = onResult)
    }

    private fun addResolved(
        resolved: ResolvedCreator,
        checkImmediately: Boolean,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val id = repository.addOrPromoteCreator(resolved, checkImmediately = checkImmediately)
            if (id != null) {
                onResult(true, "Tracking @${resolved.username}")
            } else {
                onResult(false, "Could not add creator")
            }
        }
    }

    fun promoteSuggestion(creatorId: Long) {
        viewModelScope.launch {
            repository.promoteSuggestion(creatorId, checkImmediately = true)
        }
    }

    fun dismissSuggestion(creatorId: Long) {
        viewModelScope.launch {
            repository.dismissSuggestion(creatorId)
        }
    }

    fun checkCreator(creatorId: Long) {
        repository.launchSingleCheck(creatorId, fullScan = false)
    }

    fun checkAll() {
        repository.startBatchCheckAll()
    }

    fun stopBatchCheck() {
        repository.stopBatchCheck()
    }

    fun markAllSeen(creatorId: Long) {
        viewModelScope.launch {
            repository.markAllSeen(creatorId)
        }
    }

    fun removeCreator(creatorId: Long) {
        viewModelScope.launch {
            repository.removeCreator(creatorId)
        }
    }
}
