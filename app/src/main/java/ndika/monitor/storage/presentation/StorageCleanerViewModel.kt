package ndika.monitor.storage.presentation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ndika.monitor.storage.domain.IStorageCleanerRepository
import ndika.monitor.storage.domain.StorageCleanerRepositoryImpl
import ndika.monitor.storage.model.CleanupCategory
import ndika.monitor.storage.model.StorageOpProgress

class StorageCleanerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: IStorageCleanerRepository = StorageCleanerRepositoryImpl(application)

    private val _uiState = MutableStateFlow(StorageCleanerUiState())
    val uiState: StateFlow<StorageCleanerUiState> = _uiState.asStateFlow()

    init {
        refreshStatus()
        scan()
    }

    fun refreshStatus() {
        _uiState.update { it.copy(isShizukuReady = repository.checkPrerequisites()) }
    }

    fun scan() {
        viewModelScope.launch {
            repository.scanForRecommendations().collect { progress ->
                when (progress) {
                    is StorageOpProgress.Scanning -> _uiState.update {
                        it.copy(isBusy = true, progress = progress, statusMessage = progress.message, errorMessage = null)
                    }
                    is StorageOpProgress.Scanned -> _uiState.update {
                        it.copy(
                            isBusy = false,
                            progress = progress,
                            snapshot = progress.snapshot,
                            warningLevel = progress.warningLevel,
                            recommendations = progress.recommendations,
                            selectedCategories = progress.recommendations
                                .filter { item -> item.isSelectedByDefault }
                                .map { item -> item.category }
                                .toSet(),
                            statusMessage = null
                        )
                    }
                    is StorageOpProgress.Error -> _uiState.update {
                        it.copy(isBusy = false, progress = progress, errorMessage = progress.errorMessage)
                    }
                    else -> Unit
                }
            }
        }
    }

    fun toggleCategory(category: CleanupCategory, isChecked: Boolean) {
        _uiState.update { state ->
            val updated = state.selectedCategories.toMutableSet()
            if (isChecked) updated.add(category) else updated.remove(category)
            state.copy(selectedCategories = updated)
        }
    }

    fun cleanSelected() {
        val state = _uiState.value
        val itemsToClean = state.recommendations.filter { it.category in state.selectedCategories }
        if (itemsToClean.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Pilih minimal satu item untuk dibersihkan.") }
            return
        }

        viewModelScope.launch {
            repository.cleanSelected(itemsToClean).collect { progress ->
                when (progress) {
                    is StorageOpProgress.Cleaning -> _uiState.update {
                        it.copy(isBusy = true, progress = progress, statusMessage = progress.message, errorMessage = null)
                    }
                    is StorageOpProgress.Cleaned -> {
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                progress = progress,
                                snapshot = progress.snapshotAfter,
                                statusMessage = "Pembersihan selesai!"
                            )
                        }
                        scan() // refresh daftar rekomendasi & snapshot terbaru
                    }
                    is StorageOpProgress.Error -> _uiState.update {
                        it.copy(isBusy = false, progress = progress, errorMessage = progress.errorMessage)
                    }
                    else -> Unit
                }
            }
        }
    }
}
