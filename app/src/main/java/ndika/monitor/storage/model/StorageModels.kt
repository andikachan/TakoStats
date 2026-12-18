package ndika.monitor.storage.model

/**
 * Kategori "sampah" yang boleh dibersihkan. Semua kategori di sini HANYA menyasar
 * cache & file sisa/yatim milik aplikasi/pengguna — tidak pernah menyentuh partisi
 * /system, /vendor, /product, atau file sistem inti lainnya, agar aman dan tidak
 * berisiko membuat perangkat bootloop.
 */
enum class CleanupCategory(val displayName: String) {
    APP_CACHE("Cache Aplikasi"),
    SYSTEM_CACHE_LOG("Cache Sistem & Log"),
    RESIDUAL_GAME_DATA("Sisa Data Game/App Lama (Yatim)"),
    THUMBNAILS("Thumbnail & Cache Media"),
    LEFTOVER_APK("APK Sisa Instalasi di Download"),
    TEMP_DOWNLOADS("File Unduhan Sementara (.tmp/.part)"),
    CRASH_LOGS("Log Crash / ANR")
}

/**
 * Seberapa aman item ini dihapus.
 * AMAN     = tidak ada efek samping, akan dibuat ulang otomatis oleh sistem/app bila perlu.
 * PERHATIAN = secara teknis aman, tapi user mungkin masih butuh isinya (mis. APK installer).
 */
enum class CleanupRisk {
    AMAN,
    PERHATIAN
}

/**
 * Satu rekomendasi pembersihan yang ditampilkan ke user, sudah termasuk estimasi ukuran
 * hasil scan sehingga user tahu persis apa yang dihapus dan kira-kira berapa ruang yang
 * akan kembali.
 */
data class CleanupItem(
    val category: CleanupCategory,
    val title: String,
    val description: String,
    val risk: CleanupRisk,
    val estimatedSizeBytes: Long,
    val affectedPaths: List<String>,
    val isSelectedByDefault: Boolean,
    val requiresElevatedAccess: Boolean = true
)

/**
 * Snapshot kondisi storage saat ini (dari StatFs partisi data/internal).
 */
data class StorageSnapshot(
    val totalBytes: Long,
    val freeBytes: Long
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0L)
    val usedPercent: Int get() = if (totalBytes > 0) ((usedBytes * 100) / totalBytes).toInt() else 0
    val freePercent: Int get() = (100 - usedPercent).coerceIn(0, 100)
}

/**
 * Status peringatan storage, dikalibrasi juga untuk perangkat kapasitas kecil
 * (mis. total partisi data ~23GB pada HP 32GB).
 */
enum class StorageWarningLevel(val message: String) {
    NORMAL("Storage masih sehat."),
    WASPADA("Storage mulai penuh. Disarankan bersihkan cache secara berkala."),
    KRITIS("Storage hampir penuh! Berisiko lag, gagal update game, dan notifikasi \"Storage penuh\".")
}

object StorageThresholds {
    const val WASPADA_PERCENT_USED = 80
    const val KRITIS_PERCENT_USED = 92

    // Perangkat dengan partisi data di bawah ini dianggap "storage kecil" (contoh: 23GB)
    // sehingga ambang peringatan dibuat lebih ketat dan rekomendasi auto-select lebih agresif.
    const val SMALL_DEVICE_TOTAL_BYTES = 26L * 1024 * 1024 * 1024 // ~26 GB

    fun levelFor(snapshot: StorageSnapshot): StorageWarningLevel {
        val isSmallDevice = snapshot.totalBytes in 1..SMALL_DEVICE_TOTAL_BYTES
        val waspadaCutoff = if (isSmallDevice) WASPADA_PERCENT_USED - 5 else WASPADA_PERCENT_USED
        val kritisCutoff = if (isSmallDevice) KRITIS_PERCENT_USED - 3 else KRITIS_PERCENT_USED
        return when {
            snapshot.usedPercent >= kritisCutoff -> StorageWarningLevel.KRITIS
            snapshot.usedPercent >= waspadaCutoff -> StorageWarningLevel.WASPADA
            else -> StorageWarningLevel.NORMAL
        }
    }
}

/**
 * Status proses scan & pembersihan, dipakai sebagai Flow emit layaknya BoostProgress
 * pada modul Game Booster.
 */
sealed class StorageOpProgress {
    object Idle : StorageOpProgress()

    data class Scanning(
        val message: String,
        val progressPercentage: Int
    ) : StorageOpProgress()

    data class Scanned(
        val snapshot: StorageSnapshot,
        val warningLevel: StorageWarningLevel,
        val recommendations: List<CleanupItem>
    ) : StorageOpProgress()

    data class Cleaning(
        val message: String,
        val progressPercentage: Int
    ) : StorageOpProgress()

    data class Cleaned(
        val freedBytes: Long,
        val snapshotAfter: StorageSnapshot,
        val summaryLogs: List<String>
    ) : StorageOpProgress()

    data class Error(val errorMessage: String) : StorageOpProgress()
}

/**
 * Util format ukuran file manusiawi (mis. 1536 -> "1.5 KB").
 */
fun formatBytesHuman(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return if (unitIndex == 0) "${value.toInt()} ${units[unitIndex]}"
    else String.format("%.1f %s", value, units[unitIndex])
}
