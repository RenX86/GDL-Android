package com.renx86.gdlapp.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.renx86.gdlapp.CreatorFeedRoute
import com.renx86.gdlapp.data.CreatorCheckState
import com.renx86.gdlapp.data.CreatorTrackingRepository
import com.renx86.gdlapp.data.db.DiscoveredPostEntity
import com.renx86.gdlapp.data.db.DiscoveredPostStatus
import com.renx86.gdlapp.data.db.TrackedCreatorEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CreatorFeedViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: CreatorTrackingRepository
) : ViewModel() {

    val creatorId: Long = savedStateHandle.toRoute<CreatorFeedRoute>().creatorId

    val creator: StateFlow<TrackedCreatorEntity?> = repository.observeCreator(creatorId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val posts: StateFlow<List<DiscoveredPostEntity>> = repository.observePosts(creatorId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val checkState: StateFlow<CreatorCheckState> = repository.checkState

    private val _selectedPostIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedPostIds: StateFlow<Set<Long>> = _selectedPostIds.asStateFlow()

    fun toggleSelection(postId: Long) {
        _selectedPostIds.update { current ->
            if (postId in current) current - postId else current + postId
        }
    }

    fun selectAllNew() {
        val newIds = posts.value.filter { it.status == DiscoveredPostStatus.NEW }.map { it.id }.toSet()
        _selectedPostIds.value = newIds
    }

    fun clearSelection() {
        _selectedPostIds.value = emptySet()
    }

    fun refresh(fullScan: Boolean = false) {
        repository.launchSingleCheck(creatorId, fullScan = fullScan)
    }

    fun cancelCheck() {
        repository.cancelSingleCheck(creatorId)
    }

    fun downloadSelected(onQueued: (Int) -> Unit) {
        val ids = _selectedPostIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val count = repository.downloadSelectedPosts(ids)
            _selectedPostIds.value = emptySet()
            onQueued(count)
        }
    }

    fun downloadSingle(postId: Long, onQueued: (Int) -> Unit) {
        viewModelScope.launch {
            val count = repository.downloadSelectedPosts(setOf(postId))
            _selectedPostIds.update { it - postId }
            onQueued(count)
        }
    }

    fun dismissSelected() {
        val ids = _selectedPostIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.dismissSelectedPosts(ids)
            _selectedPostIds.value = emptySet()
        }
    }

    fun dismissSingle(postId: Long) {
        viewModelScope.launch {
            repository.dismissSelectedPosts(setOf(postId))
            _selectedPostIds.update { it - postId }
        }
    }

    fun markAllSeen() {
        viewModelScope.launch {
            repository.markAllSeen(creatorId)
            _selectedPostIds.value = emptySet()
        }
    }

    fun removeCreator(onRemoved: () -> Unit) {
        viewModelScope.launch {
            repository.removeCreator(creatorId)
            onRemoved()
        }
    }
}
