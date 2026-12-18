package ndika.monitor.debloat.domain

import ndika.monitor.debloat.model.DebloatOpResult
import ndika.monitor.debloat.model.SystemAppInfo

interface ISystemDebloatRepository {

    fun checkPrerequisites(): Boolean

    /** Pindai semua aplikasi sistem terpasang, ditandai mana yang bloatware dikenal & mana yang dilindungi. */
    suspend fun scanSystemApps(): List<SystemAppInfo>

    /**
     * Nonaktifkan app sistem (reversibel 100%). Ini aksi yang DIREKOMENDASIKAN sebagai default
     * karena langsung menghentikan app (bebas RAM & tidak lagi mengganggu) tanpa risiko apa pun.
     */
    suspend fun disableApp(packageName: String): DebloatOpResult

    /**
     * "Uninstall" app sistem untuk user saat ini saja — file APK asli di /system TIDAK dihapus,
     * hanya disembunyikan dari user ini. Lebih "bersih" dari disable, tapi di sebagian OEM
     * butuh factory reset untuk memulihkan sepenuhnya, jadi ditandai risiko "Perhatian".
     */
    suspend fun uninstallForCurrentUser(packageName: String): DebloatOpResult

    /** Mengaktifkan/memulihkan kembali app yang sebelumnya dinonaktifkan atau di-uninstall-for-user. */
    suspend fun restoreApp(packageName: String): DebloatOpResult
}
