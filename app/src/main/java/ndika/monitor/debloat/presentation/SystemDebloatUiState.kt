package ndika.monitor.debloat.presentation

import ndika.monitor.debloat.model.SystemAppInfo

data class SystemDebloatUiState(
    val isShizukuReady: Boolean = false,
    val isLoading: Boolean = false,
    val isBusyPackage: String? = null,
    val apps: List<SystemAppInfo> = emptyList(),
    val searchQuery: String = "",
    val showOnlyBloatware: Boolean = true,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val filteredApps: List<SystemAppInfo>
        get() = apps
            .filter { !showOnlyBloatware || it.isKnownBloatware }
            .filter {
                searchQuery.isBlank() ||
                    it.appName.contains(searchQuery, ignoreCase = true) ||
                    it.packageName.contains(searchQuery, ignoreCase = true)
            }
}
