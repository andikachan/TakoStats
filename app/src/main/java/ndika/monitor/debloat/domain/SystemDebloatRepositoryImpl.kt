package ndika.monitor.debloat.domain

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ndika.monitor.booster.executor.IShizukuShellExecutor
import ndika.monitor.booster.executor.ShizukuShellExecutor
import ndika.monitor.debloat.model.DebloatOpResult
import ndika.monitor.debloat.model.DebloatRisk
import ndika.monitor.debloat.model.KnownBloatwareCatalog
import ndika.monitor.debloat.model.ProtectedPackages
import ndika.monitor.debloat.model.SystemAppInfo

/**
 * Lihat catatan keamanan lengkap di DebloatModels.kt: repository ini TIDAK PERNAH menghapus
 * file APK dari partisi /system. Semua aksi memakai `pm disable-user` / `pm uninstall --user 0`
 * yang reversibel dan tidak menyentuh partisi sistem, sehingga tidak berisiko bootloop.
 */
class SystemDebloatRepositoryImpl(
    private val context: Context,
    private val shellExecutor: IShizukuShellExecutor = ShizukuShellExecutor()
) : ISystemDebloatRepository {

    private val packageManager = context.packageManager
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    override fun checkPrerequisites(): Boolean {
        return shellExecutor.isShizukuAvailable() && shellExecutor.hasPermission()
    }

    override suspend fun scanSystemApps(): List<SystemAppInfo> = withContext(Dispatchers.IO) {
        val dynamicProtected = buildDynamicProtectedSet()
        val runningPackages = runningProcessPackages()

        val apps = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getInstalledApplications(0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        apps
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0 }
            .map { app ->
                val pkg = app.packageName
                val isProtected = ProtectedPackages.isProtected(pkg, context.packageName) || pkg in dynamicProtected
                val bloatNote = KnownBloatwareCatalog.infoFor(pkg)
                val risk = when {
                    isProtected -> DebloatRisk.DILINDUNGI
                    bloatNote != null -> DebloatRisk.AMAN
                    else -> DebloatRisk.PERHATIAN
                }
                SystemAppInfo(
                    packageName = pkg,
                    appName = try { packageManager.getApplicationLabel(app).toString() } catch (_: Exception) { pkg },
                    isCurrentlyEnabled = isAppEnabled(pkg),
                    isKnownBloatware = bloatNote != null,
                    isRunningNow = pkg in runningPackages,
                    risk = risk,
                    reasonNote = bloatNote ?: if (isProtected) {
                        "Komponen inti sistem/Android — wajib tetap aktif agar perangkat berjalan normal."
                    } else {
                        "App sistem bawaan vendor, belum dikenali katalog. Periksa dulu fungsinya sebelum menonaktifkan."
                    }
                )
            }
            .sortedWith(
                compareByDescending<SystemAppInfo> { it.isKnownBloatware }
                    .thenByDescending { it.isRunningNow }
                    .thenBy { it.appName.lowercase() }
            )
    }

    override suspend fun disableApp(packageName: String): DebloatOpResult = withContext(Dispatchers.IO) {
        blockedResultOrNull(packageName)?.let { return@withContext it }
        if (!checkPrerequisites()) {
            return@withContext DebloatOpResult.Failed(packageName, "Izin Shizuku diperlukan.")
        }
        val res = shellExecutor.executeCommand("pm disable-user --user 0 $packageName", timeoutMs = 8000L)
        shellExecutor.executeCommand("am force-stop $packageName", timeoutMs = 3000L)
        return@withContext if (res.isSuccess) {
            DebloatOpResult.Success(packageName, ndika.monitor.debloat.model.DebloatAction.DISABLE, "Dinonaktifkan & dihentikan.")
        } else {
            DebloatOpResult.Failed(packageName, res.output.ifBlank { "Gagal menonaktifkan $packageName." })
        }
    }

    override suspend fun uninstallForCurrentUser(packageName: String): DebloatOpResult = withContext(Dispatchers.IO) {
        blockedResultOrNull(packageName)?.let { return@withContext it }
        if (!checkPrerequisites()) {
            return@withContext DebloatOpResult.Failed(packageName, "Izin Shizuku diperlukan.")
        }
        val res = shellExecutor.executeCommand("pm uninstall --user 0 $packageName", timeoutMs = 10000L)
        return@withContext if (res.isSuccess || res.stdout.contains("Success", ignoreCase = true)) {
            DebloatOpResult.Success(
                packageName,
                ndika.monitor.debloat.model.DebloatAction.UNINSTALL_FOR_USER,
                "Di-uninstall untuk user ini (APK asli di sistem tidak dihapus)."
            )
        } else {
            DebloatOpResult.Failed(packageName, res.output.ifBlank { "Gagal uninstall $packageName." })
        }
    }

    override suspend fun restoreApp(packageName: String): DebloatOpResult = withContext(Dispatchers.IO) {
        if (!checkPrerequisites()) {
            return@withContext DebloatOpResult.Failed(packageName, "Izin Shizuku diperlukan.")
        }
        shellExecutor.executeCommand("pm install-existing --user 0 $packageName", timeoutMs = 10000L)
        val enableRes = shellExecutor.executeCommand("pm enable $packageName", timeoutMs = 8000L)
        return@withContext if (enableRes.isSuccess) {
            DebloatOpResult.Success(packageName, ndika.monitor.debloat.model.DebloatAction.RESTORE, "Dipulihkan & diaktifkan kembali.")
        } else {
            DebloatOpResult.Failed(packageName, enableRes.output.ifBlank { "Gagal memulihkan $packageName." })
        }
    }

    /** Pengecekan blokir terakhir yang SELALU dijalankan di repository, terlepas dari apa pun input dari UI. */
    private fun blockedResultOrNull(packageName: String): DebloatOpResult? {
        val dynamicProtected = buildDynamicProtectedSet()
        return if (ProtectedPackages.isProtected(packageName, context.packageName) || packageName in dynamicProtected) {
            DebloatOpResult.Blocked(
                packageName,
                "Paket ini adalah komponen inti sistem/Android dan diblokir permanen demi keamanan perangkat."
            )
        } else null
    }

    private fun isAppEnabled(packageName: String): Boolean {
        return try {
            val setting = packageManager.getApplicationEnabledSetting(packageName)
            setting == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                setting == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        } catch (_: Exception) {
            true
        }
    }

    private fun runningProcessPackages(): Set<String> {
        return try {
            activityManager.runningAppProcesses
                ?.flatMap { it.pkgList?.toList() ?: emptyList() }
                ?.toSet()
                ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    /** Launcher (home) & IME aktif saat ini dilindungi secara dinamis — beda-beda tiap perangkat/user. */
    private fun buildDynamicProtectedSet(): Set<String> {
        val dynamic = mutableSetOf<String>()
        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.resolveActivity(homeIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION")
                packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            resolveInfo?.activityInfo?.packageName?.let { dynamic.add(it) }
        } catch (_: Exception) {}

        try {
            val ime = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            if (!ime.isNullOrBlank()) {
                val imePkg = ime.substringBefore("/")
                if (imePkg.isNotBlank()) dynamic.add(imePkg)
            }
        } catch (_: Exception) {}

        return dynamic
    }
}
