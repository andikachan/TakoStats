package ndika.monitor.util

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Detects which installed apps implement android.net.VpnService, so the
 * rest of the app (Game Booster's background purge, Keep Alive app picker)
 * can automatically protect active VPN apps from being force-stopped, no
 * matter which VPN client the user has installed.
 *
 * Detection is generic: any app registering a service that requires
 * android.permission.BIND_VPN_SERVICE in its manifest is, by Android
 * framework rules, a VPN app (this is the same contract VpnService itself
 * enforces), so there is no need to hardcode package names per vendor.
 */
object VpnPackageDetector {

    private const val BIND_VPN_SERVICE_PERMISSION = "android.permission.BIND_VPN_SERVICE"

    fun detectInstalledVpnPackages(context: Context): Set<String> {
        val packageManager = context.packageManager
        val vpnPackages = mutableSetOf<String>()
        try {
            val installedApps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getInstalledApplications(0)
            }

            for (app in installedApps) {
                try {
                    val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        packageManager.getPackageInfo(
                            app.packageName,
                            PackageManager.PackageInfoFlags.of(PackageManager.GET_SERVICES.toLong())
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        packageManager.getPackageInfo(app.packageName, PackageManager.GET_SERVICES)
                    }
                    val hasVpnService = pkgInfo.services?.any { it.permission == BIND_VPN_SERVICE_PERMISSION } ?: false
                    if (hasVpnService) {
                        vpnPackages.add(app.packageName)
                    }
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
        return vpnPackages
    }
}
