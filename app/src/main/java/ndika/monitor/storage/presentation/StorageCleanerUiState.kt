package ndika.monitor.storage.presentation

import ndika.monitor.storage.model.CleanupItem
import ndika.monitor.storage.model.StorageOpProgress
import ndika.monitor.storage.model.StorageSnapshot
import ndika.monitor.storage.model.StorageWarningLevel

data class StorageCleanerUiState(
    val isShizukuReady: Boolean = false,
    val isBusy: Boolean = false,
    val snapshot: StorageSnapshot? = null,
    val warningLevel: StorageWarningLevel = StorageWarningLevel.NORMAL,
    val recommendations: List<CleanupItem> = emptyList(),
    val selectedCategories: Set<ndika.monitor.storage.model.CleanupCategory> = emptySet(),
    val progress: StorageOpProgress = StorageOpProgress.Idle,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val selectedSizeBytes: Long
        get() = recommendations.filter { it.category in selectedCategories }.sumOf { it.estimatedSizeBytes }
}
