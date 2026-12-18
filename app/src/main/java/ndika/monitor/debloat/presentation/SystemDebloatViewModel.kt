package ndika.monitor.debloat.presentation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ndika.monitor.debloat.domain.ISystemDebloatRepository
import ndika.monitor.debloat.domain.SystemDebloatRepositoryImpl
import ndika.monitor.debloat.model.DebloatOpResult

class SystemDebloatViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: ISystemDebloatRepository = SystemDebloatRepositoryImpl(application)

    private val _uiState = MutableStateFlow(SystemDebloatUiState())
    val uiState: StateFlow<SystemDebloatUiState> = _uiState.asStateFlow()

    init {
        refreshStatus()
        scan()
    }

    fun refreshStatus() {
        _uiState.update { it.copy(isShizukuReady = repository.checkPrerequisites()) }
    }

    fun scan() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val apps = repository.scanSystemApps()
            _uiState.update { it.copy(isLoading = false, apps = apps) }
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setShowOnlyBloatware(showOnly: Boolean) {
        _uiState.update { it.copy(showOnlyBloatware = showOnly) }
    }

    fun disableApp(packageName: String) = runAction(packageName) { repository.disableApp(packageName) }

    fun uninstallForCurrentUser(packageName: String) = runAction(packageName) { repository.uninstallForCurrentUser(packageName) }

    fun restoreApp(packageName: String) = runAction(packageName) { repository.restoreApp(packageName) }

    private fun runAction(packageName: String, block: suspend () -> DebloatOpResult) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusyPackage = packageName, errorMessage = null, statusMessage = null) }
            when (val result = block()) {
                is DebloatOpResult.Success -> _uiState.update {
                    it.copy(isBusyPackage = null, statusMessage = "${result.packageName}: ${result.message}")
                }
                is DebloatOpResult.Blocked -> _uiState.update {
                    it.copy(isBusyPackage = null, errorMessage = "Diblokir: ${result.reason}")
                }
                is DebloatOpResult.Failed -> _uiState.update {
                    it.copy(isBusyPackage = null, errorMessage = result.errorMessage)
                }
            }
            scan()
        }
    }
}
