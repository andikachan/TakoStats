package ndika.monitor.debloat.domain

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager as AndroidStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ndika.monitor.booster.executor.IShizukuShellExecutor
import ndika.monitor.booster.executor.ShizukuShellExecutor
import ndika.monitor.booster.model.ShellResult
import ndika.monitor.debloat.model.AppUserState
import ndika.monitor.debloat.model.BloatwareCatalog
import ndika.monitor.debloat.model.SystemAppEntry

/**
 * Manages system/pre-installed apps through Shizuku's ADB-level shell access
 * (the same mechanism Game Booster already uses). On a non-rooted device,
 * Android does not let a normal app delete another app's APK out of the
 * read-only /system partition — what IS possible, and what this repository
 * does, is:
 *
 *  - "Uninstall" -> `pm uninstall --user 0 <pkg>` : removes the app and its
 *    data for the current user only. This is reversible (see [restoreApp])
 *    and is the same safe technique used by well-known debloating tools.
 *  - "Disable" -> `pm disable-user --user 0 <pkg>` : stops the app from
 *    running or showing in the launcher, without touching its data.
 *
 * Both require Shizuku to be running and granted, because a normal app does
 * not hold android.permission.DELETE_PACKAGES / CHANGE_COMPONENT_ENABLED_STATE
 * for other apps on its own.
 */
class SystemAppManagerRepository(
    private val context: Context,
    private val shellExecutor: IShizukuShellExecutor = ShizukuShellExecutor()
) {
    private val packageManager = context.packageManager

    fun checkPrerequisites(): Boolean = shellExecutor.isShizukuAvailable() && shellExecutor.hasPermission()

    suspend fun listApps(): List<SystemAppEntry> = withContext(Dispatchers.IO) {
        val enabledPkgs = runPmList("").toMutableSet()
        val disabledPkgs = runPmList("-d")
        val everExistedPkgs = runPmList("-u")
        val uninstalledForUserPkgs = everExistedPkgs - enabledPkgs

        val allPackageNames = enabledPkgs + uninstalledForUserPkgs
        val result = mutableListOf<SystemAppEntry>()

        for (pkg in allPackageNames) {
            if (pkg == context.packageName) continue

            val state = when {
                uninstalledForUserPkgs.contains(pkg) -> AppUserState.UNINSTALLED_FOR_USER
                disabledPkgs.contains(pkg) -> AppUserState.DISABLED
                else -> AppUserState.ENABLED
            }

            val appInfo = getApplicationInfoSafe(pkg) ?: continue
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            // Only surface system/pre-installed apps here — regular user-installed
            // apps already have a normal uninstall flow from the launcher/Settings.
            if (!isSystem) continue

            val isUpdatedSystem = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            val label = try {
                packageManager.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                pkg
            }
            val icon = try {
                packageManager.getApplicationIcon(appInfo)
            } catch (_: Exception) {
                null
            }
            val size = if (state == AppUserState.UNINSTALLED_FOR_USER) 0L else querySizeBytes(pkg)

            result.add(
                SystemAppEntry(
                    packageName = pkg,
                    appName = label,
                    icon = icon,
                    isSystemApp = isSystem,
                    isUpdatedSystemApp = isUpdatedSystem,
                    sizeBytes = size,
                    state = state,
                    bloatwareInfo = BloatwareCatalog.lookup(pkg)
                )
            )
        }

        result.sortWith(
            compareByDescending<SystemAppEntry> { it.isRecommended }
                .thenByDescending { it.sizeBytes }
                .thenBy { it.appName.lowercase() }
        )
        result
    }

    suspend fun uninstallForCurrentUser(packageName: String): ShellResult = withContext(Dispatchers.IO) {
        if (!checkPrerequisites()) return@withContext ShellResult.failure("Shizuku is not ready.")
        shellExecutor.executeCommand("pm uninstall --user 0 $packageName", timeoutMs = 20000L)
    }

    suspend fun disableApp(packageName: String): ShellResult = withContext(Dispatchers.IO) {
        if (!checkPrerequisites()) return@withContext ShellResult.failure("Shizuku is not ready.")
        // Force-stop first so a disabled-but-still-running process doesn't linger in RAM.
        shellExecutor.executeCommand("am force-stop $packageName", timeoutMs = 3000L)
        shellExecutor.executeCommand("pm disable-user --user 0 $packageName", timeoutMs = 10000L)
    }

    suspend fun enableApp(packageName: String): ShellResult = withContext(Dispatchers.IO) {
        if (!checkPrerequisites()) return@withContext ShellResult.failure("Shizuku is not ready.")
        shellExecutor.executeCommand("pm enable $packageName", timeoutMs = 10000L)
    }

    /** Restores an app previously uninstalled-for-user; the base APK is still on the device. */
    suspend fun restoreApp(packageName: String): ShellResult = withContext(Dispatchers.IO) {
        if (!checkPrerequisites()) return@withContext ShellResult.failure("Shizuku is not ready.")
        shellExecutor.executeCommand("cmd package install-existing $packageName", timeoutMs = 20000L)
    }

    private suspend fun runPmList(flag: String): Set<String> {
        if (!checkPrerequisites()) return emptySet()
        val cmd = if (flag.isBlank()) "pm list packages" else "pm list packages $flag"
        val res = shellExecutor.executeCommand(cmd, timeoutMs = 15000L)
        if (!res.isSuccess) return emptySet()
        return res.stdout.lineSequence()
            .map { it.trim().removePrefix("package:").trim() }
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun getApplicationInfoSafe(packageName: String): ApplicationInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun querySizeBytes(packageName: String): Long {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val storageStatsManager = context.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
                val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as AndroidStorageManager
                val uuid = storageManager.getUuidForPath(context.dataDir)
                val stats = storageStatsManager.queryStatsForPackage(uuid, packageName, Process.myUserHandle())
                stats.appBytes + stats.dataBytes + stats.cacheBytes
            } else {
                0L
            }
        } catch (_: Exception) {
            0L
        }
    }
}
