package ndika.monitor.storage.domain

import kotlinx.coroutines.flow.Flow
import ndika.monitor.storage.model.CleanupItem
import ndika.monitor.storage.model.StorageOpProgress
import ndika.monitor.storage.model.StorageSnapshot

/**
 * Kontrak untuk fitur Storage Cleaner: memindai file/cache yang aman dihapus,
 * lalu membersihkannya berdasarkan pilihan user.
 */
interface IStorageCleanerRepository {

    /** Shizuku/root tersedia & diizinkan — dibutuhkan untuk akses path terproteksi. */
    fun checkPrerequisites(): Boolean

    /** Ambil kondisi storage saat ini secara instan (tanpa scan berat). */
    fun getStorageSnapshot(): StorageSnapshot

    /**
     * Memindai seluruh kategori sampah, menghitung estimasi ukurannya, dan
     * mengembalikan daftar rekomendasi beserta level peringatan storage.
     */
    fun scanForRecommendations(): Flow<StorageOpProgress>

    /**
     * Menghapus hanya item yang dipilih user. Tidak pernah menyentuh partisi sistem.
     */
    fun cleanSelected(items: List<CleanupItem>): Flow<StorageOpProgress>
}
