package ndika.monitor.storage.domain

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import ndika.monitor.booster.executor.IShizukuShellExecutor
import ndika.monitor.booster.executor.ShizukuShellExecutor
import ndika.monitor.storage.model.CleanupCategory
import ndika.monitor.storage.model.CleanupItem
import ndika.monitor.storage.model.CleanupRisk
import ndika.monitor.storage.model.StorageOpProgress
import ndika.monitor.storage.model.StorageSnapshot
import ndika.monitor.storage.model.StorageThresholds
import ndika.monitor.storage.model.formatBytesHuman

/**
 * IMPORTANT (keamanan):
 * Kelas ini HANYA membersihkan cache aplikasi, file thumbnail, file unduhan sementara,
 * APK sisa instalasi, log crash, dan folder data/OBB "yatim" milik aplikasi yang sudah
 * di-uninstall. Tidak pernah menjalankan `rm -rf` ke /system, /vendor, /product, atau
 * /data/system — menghapus file-file itu bisa membuat perangkat gagal booting.
 */
class StorageCleanerRepositoryImpl(
    private val context: Context,
    private val shellExecutor: IShizukuShellExecutor = ShizukuShellExecutor()
) : IStorageCleanerRepository {

    private val packageManager = context.packageManager

    override fun checkPrerequisites(): Boolean {
        return shellExecutor.isShizukuAvailable() && shellExecutor.hasPermission()
    }

    override fun getStorageSnapshot(): StorageSnapshot {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.blockCountLong * stat.blockSizeLong
        val free = stat.availableBlocksLong * stat.blockSizeLong
        return StorageSnapshot(totalBytes = total, freeBytes = free)
    }

    override fun scanForRecommendations(): Flow<StorageOpProgress> = flow {
        emit(StorageOpProgress.Scanning("Memeriksa kondisi storage...", 5))
        val snapshot = getStorageSnapshot()
        val warningLevel = StorageThresholds.levelFor(snapshot)

        val hasElevated = checkPrerequisites()
        val recommendations = mutableListOf<CleanupItem>()

        // 1. Cache aplikasi (biasanya penyumbang terbesar lonjakan storage)
        emit(StorageOpProgress.Scanning("Menghitung cache aplikasi...", 20))
        val appCacheBytes = if (hasElevated) {
            duKb("/data/data/*/cache /sdcard/Android/data/*/cache") * 1024L
        } else 0L
        recommendations.add(
            CleanupItem(
                category = CleanupCategory.APP_CACHE,
                title = "Cache Aplikasi",
                description = "File sementara dari semua aplikasi pihak ketiga (gambar, data preload game, dll). " +
                    "Aman dihapus — akan dibuat ulang otomatis saat aplikasi dibuka lagi, tanpa kehilangan data login/save game.",
                risk = CleanupRisk.AMAN,
                estimatedSizeBytes = appCacheBytes,
                affectedPaths = listOf("/data/data/*/cache", "/sdcard/Android/data/*/cache"),
                isSelectedByDefault = true
            )
        )

        // 2. Cache sistem & log (logcat buffer, dalvik profile scratch, dsb.)
        emit(StorageOpProgress.Scanning("Menghitung cache & log sistem...", 35))
        val systemCacheBytes = if (hasElevated) duKb("/data/system/*cache* /data/log") * 1024L else 0L
        recommendations.add(
            CleanupItem(
                category = CleanupCategory.SYSTEM_CACHE_LOG,
                title = "Cache Sistem & Buffer Log",
                description = "Buffer logcat dan cache internal sistem Android. Menghapus ini tidak mempengaruhi " +
                    "aplikasi atau data apa pun — hanya menjalankan trim penyimpanan bawaan Android (fstrim).",
                risk = CleanupRisk.AMAN,
                estimatedSizeBytes = systemCacheBytes,
                affectedPaths = listOf("logcat buffer", "fstrim"),
                isSelectedByDefault = true
            )
        )

        // 3. Data/OBB "yatim" — folder milik app yang sudah di-uninstall tapi filenya tertinggal.
        // Ini sering jadi penyebab utama storage "ngelonjak" setelah install-uninstall game besar.
        emit(StorageOpProgress.Scanning("Mencari sisa data game/app yang sudah dihapus...", 50))
        val orphanDirs = findOrphanedDataDirs()
        val orphanBytes = if (orphanDirs.isNotEmpty()) {
            duKb(orphanDirs.joinToString(" ") { "\"/sdcard/Android/data/$it\" \"/sdcard/Android/obb/$it\"" }) * 1024L
        } else 0L
        recommendations.add(
            CleanupItem(
                category = CleanupCategory.RESIDUAL_GAME_DATA,
                title = "Sisa Data Game/Aplikasi Lama",
                description = if (orphanDirs.isEmpty()) {
                    "Tidak ditemukan folder data/OBB yatim saat ini."
                } else {
                    "Ditemukan ${orphanDirs.size} folder data/OBB milik aplikasi yang SUDAH di-uninstall " +
                        "(${orphanDirs.take(5).joinToString(", ")}${if (orphanDirs.size > 5) ", ..." else ""}). " +
                        "Ini aman dihapus karena aplikasinya sendiri sudah tidak ada."
                },
                risk = CleanupRisk.AMAN,
                estimatedSizeBytes = orphanBytes,
                affectedPaths = orphanDirs.map { "/sdcard/Android/data/$it" },
                isSelectedByDefault = true
            )
        )

        // 4. Thumbnail & cache media
        emit(StorageOpProgress.Scanning("Menghitung cache thumbnail...", 65))
        val thumbBytes = duKb("/sdcard/DCIM/.thumbnails /sdcard/Pictures/.thumbnails") * 1024L
        recommendations.add(
            CleanupItem(
                category = CleanupCategory.THUMBNAILS,
                title = "Thumbnail Galeri & Media",
                description = "Pratinjau kecil foto/video yang dibuat otomatis oleh galeri. Akan dibuat ulang " +
                    "otomatis saat galeri dibuka lagi; foto/video asli tidak terpengaruh sama sekali.",
                risk = CleanupRisk.AMAN,
                estimatedSizeBytes = thumbBytes,
                affectedPaths = listOf("/sdcard/DCIM/.thumbnails", "/sdcard/Pictures/.thumbnails"),
                isSelectedByDefault = true
            )
        )

        // 5. APK sisa instalasi di folder Download
        emit(StorageOpProgress.Scanning("Mencari APK sisa instalasi...", 78))
        val apkBytes = duKbFind("/sdcard/Download", "*.apk") * 1024L
        recommendations.add(
            CleanupItem(
                category = CleanupCategory.LEFTOVER_APK,
                title = "File APK di Folder Download",
                description = "File instalasi (.apk) yang sudah terpakai untuk install game/aplikasi. Aman dihapus " +
                    "selama kamu tidak butuh file installernya lagi untuk dibagikan/diinstal ulang nanti.",
                risk = CleanupRisk.PERHATIAN,
                estimatedSizeBytes = apkBytes,
                affectedPaths = listOf("/sdcard/Download/*.apk"),
                isSelectedByDefault = false
            )
        )

        // 6. File unduhan sementara
        emit(StorageOpProgress.Scanning("Mencari file unduhan sementara...", 88))
        val tempBytes = duKbFindMulti("/sdcard", listOf("*.tmp", "*.part", "*.crdownload")) * 1024L
        recommendations.add(
            CleanupItem(
                category = CleanupCategory.TEMP_DOWNLOADS,
                title = "File Unduhan Sementara (.tmp/.part)",
                description = "Pecahan file unduhan yang gagal/belum selesai. Tidak bisa dipakai dan aman dihapus.",
                risk = CleanupRisk.AMAN,
                estimatedSizeBytes = tempBytes,
                affectedPaths = listOf("*.tmp", "*.part", "*.crdownload"),
                isSelectedByDefault = true
            )
        )

        // 7. Log crash / ANR (butuh akses root, opsional)
        emit(StorageOpProgress.Scanning("Menghitung log crash...", 95))
        val crashBytes = if (hasElevated) duKb("/data/anr /data/tombstones") * 1024L else 0L
        recommendations.add(
            CleanupItem(
                category = CleanupCategory.CRASH_LOGS,
                title = "Log Crash & ANR",
                description = "Dump teknis saat aplikasi force-close/freeze. Hanya berguna untuk debugging developer, " +
                    "aman dihapus untuk penggunaan sehari-hari.",
                risk = CleanupRisk.PERHATIAN,
                estimatedSizeBytes = crashBytes,
                affectedPaths = listOf("/data/anr", "/data/tombstones"),
                isSelectedByDefault = false
            )
        )

        emit(StorageOpProgress.Scanned(
            snapshot = snapshot,
            warningLevel = warningLevel,
            recommendations = recommendations.sortedByDescending { it.estimatedSizeBytes }
        ))
    }.flowOn(Dispatchers.IO)

    override fun cleanSelected(items: List<CleanupItem>): Flow<StorageOpProgress> = flow {
        if (items.isEmpty()) {
            emit(StorageOpProgress.Error("Tidak ada item yang dipilih untuk dibersihkan."))
            return@flow
        }
        if (!checkPrerequisites()) {
            emit(StorageOpProgress.Error("Izin Shizuku diperlukan untuk membersihkan cache & file sisa sistem."))
            return@flow
        }

        val before = getStorageSnapshot()
        val logs = mutableListOf<String>()
        val total = items.size
        var done = 0

        for (item in items) {
            done++
            val pct = (done * 100) / total
            emit(StorageOpProgress.Cleaning("Membersihkan: ${item.title}...", pct))

            when (item.category) {
                CleanupCategory.APP_CACHE -> {
                    shellExecutor.executeCommand("pm trim-caches 100G", timeoutMs = 15000L)
                    // pm clear --cache-only hanya mengosongkan folder cache, bukan data/save aplikasi.
                    shellExecutor.executeCommand(
                        "for p in \$(pm list packages -3 | sed 's/^package://'); do pm clear --cache-only \$p 2>/dev/null; done",
                        timeoutMs = 60000L
                    )
                    logs.add("• Cache Aplikasi: dibersihkan (data & akun aplikasi tetap aman).")
                }
                CleanupCategory.SYSTEM_CACHE_LOG -> {
                    shellExecutor.executeCommand("logcat -b all -c", timeoutMs = 3000L)
                    shellExecutor.executeCommand("sm fstrim", timeoutMs = 15000L)
                    logs.add("• Cache & Log Sistem: dibersihkan.")
                }
                CleanupCategory.RESIDUAL_GAME_DATA -> {
                    if (item.affectedPaths.isNotEmpty()) {
                        val quoted = item.affectedPaths.joinToString(" ") { dir ->
                            "\"$dir\" \"${dir.replace("/Android/data/", "/Android/obb/")}\""
                        }
                        shellExecutor.executeCommand("rm -rf $quoted 2>/dev/null", timeoutMs = 60000L)
                    }
                    logs.add("• Sisa Data Game/App Lama: ${item.affectedPaths.size} folder yatim dihapus.")
                }
                CleanupCategory.THUMBNAILS -> {
                    shellExecutor.executeCommand(
                        "rm -rf /sdcard/DCIM/.thumbnails/* /sdcard/Pictures/.thumbnails/* 2>/dev/null",
                        timeoutMs = 15000L
                    )
                    logs.add("• Thumbnail Galeri: dibersihkan.")
                }
                CleanupCategory.LEFTOVER_APK -> {
                    shellExecutor.executeCommand("find /sdcard/Download -iname \"*.apk\" -delete 2>/dev/null", timeoutMs = 15000L)
                    logs.add("• APK sisa instalasi di Download: dihapus.")
                }
                CleanupCategory.TEMP_DOWNLOADS -> {
                    shellExecutor.executeCommand(
                        "find /sdcard -type f \\( -iname \"*.tmp\" -o -iname \"*.part\" -o -iname \"*.crdownload\" \\) -delete 2>/dev/null",
                        timeoutMs = 20000L
                    )
                    logs.add("• File unduhan sementara: dihapus.")
                }
                CleanupCategory.CRASH_LOGS -> {
                    shellExecutor.executeCommand("rm -rf /data/anr/* /data/tombstones/* 2>/dev/null", timeoutMs = 10000L)
                    logs.add("• Log crash/ANR: dihapus.")
                }
            }
        }

        val after = getStorageSnapshot()
        val freed = (after.freeBytes - before.freeBytes).coerceAtLeast(0L)

        emit(StorageOpProgress.Cleaned(
            freedBytes = freed,
            snapshotAfter = after,
            summaryLogs = logs + "Total ruang kembali: ${formatBytesHuman(freed)}."
        ))
    }.flowOn(Dispatchers.IO)

    /** Jumlahkan ukuran (KB) dari satu atau beberapa path/glob sekaligus dalam satu shell call. */
    private suspend fun duKb(pathGlobs: String): Long {
        val cmd = "du -sk $pathGlobs 2>/dev/null | awk '{sum+=\$1} END {print sum+0}'"
        val res = shellExecutor.executeCommand(cmd, timeoutMs = 25000L)
        return res.stdout.trim().toLongOrNull() ?: 0L
    }

    private suspend fun duKbFind(root: String, namePattern: String): Long {
        val cmd = "find \"$root\" -iname \"$namePattern\" -exec du -sk {} \\; 2>/dev/null | awk '{sum+=\$1} END {print sum+0}'"
        val res = shellExecutor.executeCommand(cmd, timeoutMs = 25000L)
        return res.stdout.trim().toLongOrNull() ?: 0L
    }

    private suspend fun duKbFindMulti(root: String, patterns: List<String>): Long {
        val findExpr = patterns.joinToString(" -o ") { "-iname \"$it\"" }
        val cmd = "find \"$root\" -type f \\( $findExpr \\) -exec du -sk {} \\; 2>/dev/null | awk '{sum+=\$1} END {print sum+0}'"
        val res = shellExecutor.executeCommand(cmd, timeoutMs = 25000L)
        return res.stdout.trim().toLongOrNull() ?: 0L
    }

    /** Folder di /sdcard/Android/data yang paketnya sudah tidak terinstal lagi (file yatim). */
    private suspend fun findOrphanedDataDirs(): List<String> {
        val installed = installedPackageNames()
        val res = shellExecutor.executeCommand("ls -1 /sdcard/Android/data 2>/dev/null", timeoutMs = 8000L)
        return res.stdout.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && it != context.packageName }
            .filter { it !in installed }
    }

    private fun installedPackageNames(): Set<String> {
        return try {
            val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getInstalledApplications(0)
            }
            apps.map(ApplicationInfo::packageName).toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }
}
