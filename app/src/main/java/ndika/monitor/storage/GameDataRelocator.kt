package ndika.monitor.storage

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ndika.monitor.booster.executor.IShizukuShellExecutor
import ndika.monitor.booster.executor.ShizukuShellExecutor

/**
 * Mengelola relokasi data game (App2SD-style) agar storage internal yang kecil
 * (mis. partisi data ~23GB) tidak cepat "ngelonjak" habis oleh data/OBB game berat.
 *
 * Caranya: folder /sdcard/Android/data/<pkg> milik game di-bind-mount ke lokasi lain
 * (kartu SD / partisi tambahan), sehingga game tetap membaca/menulis seperti biasa
 * tapi file fisiknya tidak lagi memenuhi partisi utama.
 */
object GameDataRelocator {

    private const val PREFS_NAME = "game_data_relocation"
    private const val KEY_PREFIX = "reloc_"

    private val shellExecutor: IShizukuShellExecutor by lazy { ShizukuShellExecutor() }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isRelocated(context: Context, packageName: String): Boolean =
        prefs(context).contains(KEY_PREFIX + packageName)

    fun getExternalPath(context: Context, packageName: String): String? =
        prefs(context).getString(KEY_PREFIX + packageName, null)

    fun listRelocatedPackages(context: Context): List<String> =
        prefs(context).all.keys.filter { it.startsWith(KEY_PREFIX) }.map { it.removePrefix(KEY_PREFIX) }

    /**
     * Memastikan bind-mount game yang sudah pernah direlokasi aktif kembali.
     * Dipanggil otomatis sebelum boost/launch game (lihat GameBoosterRepositoryImpl),
     * karena bind-mount tidak persist setelah reboot perangkat.
     */
    suspend fun ensureGameMounted(context: Context, gamePackage: String) = withContext(Dispatchers.IO) {
        val externalPath = getExternalPath(context, gamePackage) ?: return@withContext
        if (!shellExecutor.isShizukuAvailable() || !shellExecutor.hasPermission()) return@withContext

        val internalPath = "/sdcard/Android/data/$gamePackage"
        val checkRes = shellExecutor.executeCommand(
            "mountpoint -q \"$internalPath\" && echo MOUNTED || echo UNMOUNTED",
            timeoutMs = 5000L
        )
        if (!checkRes.stdout.contains("MOUNTED")) {
            shellExecutor.executeCommand("mkdir -p \"$internalPath\"", timeoutMs = 3000L)
            shellExecutor.executeCommand("mount --bind \"$externalPath\" \"$internalPath\"", timeoutMs = 10000L)
        }
    }

    /**
     * Memindahkan data game yang sudah ada ke [externalRoot] (mis. "/storage/XXXX-XXXX" kartu SD)
     * lalu bind-mount balik supaya game tidak perlu login/download ulang.
     */
    suspend fun relocate(context: Context, packageName: String, externalRoot: String): Boolean =
        withContext(Dispatchers.IO) {
            if (!shellExecutor.isShizukuAvailable() || !shellExecutor.hasPermission()) return@withContext false

            val internalPath = "/sdcard/Android/data/$packageName"
            val externalPath = "$externalRoot/NdiRelocatedGames/$packageName"

            if (!shellExecutor.executeCommand("mkdir -p \"$externalPath\"", timeoutMs = 5000L).isSuccess) {
                return@withContext false
            }
            // Salin dulu, baru hapus asal — supaya tidak ada data game yang hilang kalau proses gagal di tengah.
            shellExecutor.executeCommand("cp -a \"$internalPath/.\" \"$externalPath/\" 2>/dev/null", timeoutMs = 180000L)
            val mountRes = shellExecutor.executeCommand("mount --bind \"$externalPath\" \"$internalPath\"", timeoutMs = 10000L)

            if (mountRes.isSuccess) {
                shellExecutor.executeCommand("rm -rf \"$internalPath\"/.relocated_backup 2>/dev/null", timeoutMs = 3000L)
                prefs(context).edit().putString(KEY_PREFIX + packageName, externalPath).apply()
            }
            mountRes.isSuccess
        }

    /** Membatalkan relokasi: lepas bind-mount dan lupakan mapping-nya. */
    suspend fun restore(context: Context, packageName: String): Boolean = withContext(Dispatchers.IO) {
        val internalPath = "/sdcard/Android/data/$packageName"
        val unmountRes = shellExecutor.executeCommand("umount \"$internalPath\" 2>/dev/null", timeoutMs = 5000L)
        prefs(context).edit().remove(KEY_PREFIX + packageName).apply()
        unmountRes.isSuccess
    }
}
