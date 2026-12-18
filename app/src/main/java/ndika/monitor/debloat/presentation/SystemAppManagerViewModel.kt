package ndika.monitor.debloat.presentation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ndika.monitor.debloat.domain.SystemAppManagerRepository
import ndika.monitor.debloat.model.SystemAppEntry

enum class AppFilter {
    ALL,
    RECOMMENDED
}

data class SystemAppManagerUiState(
    val isLoading: Boolean = false,
    val isShizukuReady: Boolean = false,
    val apps: List<SystemAppEntry> = emptyList(),
    val searchQuery: String = "",
    val filter: AppFilter = AppFilter.ALL,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val visibleApps: List<SystemAppEntry>
        get() {
            var list = apps
            if (filter == AppFilter.RECOMMENDED) {
                list = list.filter { it.isRecommended }
            }
            val q = searchQuery.trim().lowercase()
            if (q.isNotEmpty()) {
                list = list.filter { it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
            }
            return list
        }

    val totalReclaimableBytes: Long
        get() = apps.filter { it.isRecommended }.sumOf { it.sizeBytes }
}

class SystemAppManagerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SystemAppManagerRepository(application.applicationContext)

    private val _uiState = MutableStateFlow(SystemAppManagerUiState())
    val uiState: StateFlow<SystemAppManagerUiState> = _uiState.asStateFlow()

    fun refreshStatus() {
        _uiState.value = _uiState.value.copy(isShizukuReady = repository.checkPrerequisites())
    }

    fun loadApps() {
        refreshStatus()
        if (!repository.checkPrerequisites()) {
            _uiState.value = _uiState.value.copy(isLoading = false, apps = emptyList())
            return
        }
        _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
        viewModelScope.launch {
            try {
                val apps = repository.listApps()
                _uiState.value = _uiState.value.copy(isLoading = false, apps = apps)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isLoading = false, errorMessage = "Failed to load apps: ${e.message}")
            }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun setFilter(filter: AppFilter) {
        _uiState.value = _uiState.value.copy(filter = filter)
    }

    fun uninstallApp(packageName: String, appName: String) {
        viewModelScope.launch {
            val result = repository.uninstallForCurrentUser(packageName)
            if (result.isSuccess) {
                _uiState.value = _uiState.value.copy(statusMessage = "$appName uninstalled for this user.")
                loadApps()
            } else {
                _uiState.value = _uiState.value.copy(errorMessage = "Failed to uninstall $appName: ${result.output}")
            }
        }
    }

    fun disableApp(packageName: String, appName: String) {
        viewModelScope.launch {
            val result = repository.disableApp(packageName)
            if (result.isSuccess) {
                _uiState.value = _uiState.value.copy(statusMessage = "$appName disabled.")
                loadApps()
            } else {
                _uiState.value = _uiState.value.copy(errorMessage = "Failed to disable $appName: ${result.output}")
            }
        }
    }

    fun enableApp(packageName: String, appName: String) {
        viewModelScope.launch {
            val result = repository.enableApp(packageName)
            if (result.isSuccess) {
                _uiState.value = _uiState.value.copy(statusMessage = "$appName enabled.")
                loadApps()
            } else {
                _uiState.value = _uiState.value.copy(errorMessage = "Failed to enable $appName: ${result.output}")
            }
        }
    }

    fun restoreApp(packageName: String, appName: String) {
        viewModelScope.launch {
            val result = repository.restoreApp(packageName)
            if (result.isSuccess) {
                _uiState.value = _uiState.value.copy(statusMessage = "$appName restored.")
                loadApps()
            } else {
                _uiState.value = _uiState.value.copy(errorMessage = "Failed to restore $appName: ${result.output}")
            }
        }
    }

    fun consumeMessages() {
        _uiState.value = _uiState.value.copy(statusMessage = null, errorMessage = null)
    }
}
