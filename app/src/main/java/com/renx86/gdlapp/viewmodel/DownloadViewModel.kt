package com.renx86.gdlapp.viewmodel

import androidx.lifecycle.ViewModel
import com.renx86.gdlapp.data.DownloadCoordinator
import com.renx86.gdlapp.data.db.DownloadHistoryEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Thin UI facade: all work lives in the application-scoped [DownloadCoordinator]. */
@HiltViewModel
class DownloadViewModel @Inject constructor(
    private val coordinator: DownloadCoordinator
) : ViewModel() {

    val downloads: StateFlow<List<DownloadHistoryEntity>> = coordinator.downloads

    fun enqueue(url: String) = coordinator.enqueue(url)

    fun cancelDownload(itemId: String) = coordinator.cancelDownload(itemId)

    fun retry(itemId: String) = coordinator.retry(itemId)

    fun removeItem(itemId: String) = coordinator.removeItem(itemId)

    fun clearAllHistory() = coordinator.clearAllHistory()
}
