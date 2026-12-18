package ndika.monitor.debloat.model

/**
 * PENTING (keamanan):
 * Modul ini TIDAK PERNAH menghapus file APK asli di partisi /system (mis. `rm -rf /system/app/...`).
 * Menghapus file sistem langsung berisiko membuat perangkat bootloop/brick dan tidak bisa
 * dibatalkan tanpa flashing ulang ROM.
 *
 * Sebagai gantinya, modul ini memakai cara standar & aman yang dipakai tool debloat Android
 * pada umumnya (ADB/Shizuku-based):
 *   - `pm disable-user --user 0 <pkg>`   -> app langsung berhenti total (tidak jalan di background,
 *                                           tidak makan RAM, hilang dari app drawer), 100% bisa
 *                                           dibalikkan kapan saja tanpa risiko.
 *   - `pm uninstall --user 0 <pkg>`      -> "uninstall" app itu untuk user saat ini saja (file APK
 *                                           asli di /system TIDAK dihapus/disentuh), masih bisa
 *                                           dipulihkan dengan `pm install-existing`.
 * Efek akhir yang user rasakan sama: app itu tidak lagi berjalan, tidak lagi muncul/mengganggu,
 * dan tidak lagi memakan RAM — tanpa risiko merusak sistem.
 */

enum class DebloatAction {
    DISABLE,
    UNINSTALL_FOR_USER,
    RESTORE
}

/**
 * AMAN        = bloatware umum (vendor assistant, app store duplikat, iklan OEM, dll), aman dinonaktifkan.
 * PERHATIAN   = app sistem yang punya fungsi tertentu (mis. NFC, cloud backup) — baca dulu sebelum menonaktifkan.
 * DILINDUNGI  = komponen inti Android/OEM yang WAJIB TIDAK BOLEH disentuh; selalu diblokir oleh repository,
 *               tidak peduli apa pun yang diminta UI, agar perangkat tidak gagal booting.
 */
enum class DebloatRisk {
    AMAN,
    PERHATIAN,
    DILINDUNGI
}

data class SystemAppInfo(
    val packageName: String,
    val appName: String,
    val isCurrentlyEnabled: Boolean,
    val isKnownBloatware: Boolean,
    val isRunningNow: Boolean,
    val risk: DebloatRisk,
    val reasonNote: String
)

sealed class DebloatOpResult {
    data class Success(val packageName: String, val action: DebloatAction, val message: String) : DebloatOpResult()
    data class Blocked(val packageName: String, val reason: String) : DebloatOpResult()
    data class Failed(val packageName: String, val errorMessage: String) : DebloatOpResult()
}

/**
 * Daftar prefix/nama paket inti yang TIDAK BOLEH dinonaktifkan/uninstall dengan cara apa pun —
 * menyangkut booting, jaringan, UI sistem, keamanan, dan Shizuku sendiri. Daftar ini sengaja
 * dibuat luas (prefix-based) supaya aman di berbagai vendor (Samsung/Xiaomi/Oppo/Vivo/dst).
 */
object ProtectedPackages {
    val EXACT = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.providers.telephony",
        "com.android.providers.settings",
        "com.android.providers.media",
        "com.android.providers.downloads",
        "com.android.bluetooth",
        "com.android.nfc",
        "com.android.shell",
        "com.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.android.keychain",
        "com.android.certinstaller",
        "com.android.captiveportallogin",
        "com.android.vpndialogs",
        "com.android.wifi.resources",
        "com.android.networkstack",
        "com.android.networkstack.inprocess",
        "com.android.inputmethod.latin",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.packageinstaller",
        "com.google.android.permissioncontroller",
        "com.google.android.networkstack",
        "com.google.android.inputmethod.latin",
        "moe.shizuku.privileged.api",
        "rikka.shizuku"
    )

    val PREFIXES = setOf(
        "com.android.server.",
        "com.android.providers.",
        "com.android.cellbroadcast",
        "com.android.wifi.",
        "com.android.networkstack.",
        "com.android.ims.",
        "com.android.incallui",
        "com.android.dialer",
        "com.android.contacts",
        "com.android.emergency",
        "com.android.settings.",
        "com.android.systemui.",
        "com.qualcomm.qti.",
        "com.mediatek.",
        "vendor."
    )

    fun isProtected(packageName: String, ownPackageName: String): Boolean {
        if (packageName == ownPackageName) return true
        if (packageName in EXACT) return true
        if (PREFIXES.any { packageName.startsWith(it) }) return true
        // Jaga-jaga: launcher (home) & IME aktif akan divalidasi secara dinamis di repository,
        // bukan hanya lewat daftar statis ini.
        return false
    }
}

/**
 * Katalog bloatware OEM yang umum ditemui (Xiaomi/Redmi/POCO, Oppo/Realme, Vivo, Samsung, serta
 * beberapa app pihak-ketiga preinstall) yang dikenal rakus RAM/berjalan di background terus-menerus
 * dan sering dikeluhkan user ("banyak yang mengganggu"). Aman dinonaktifkan untuk pemakaian harian.
 */
object KnownBloatwareCatalog {
    val ENTRIES: Map<String, String> = mapOf(
        // Xiaomi / Redmi / POCO (MIUI/HyperOS)
        "com.miui.analytics" to "Pengumpul data analitik MIUI, jalan terus di background.",
        "com.miui.msa.global" to "Mesin iklan sistem MIUI (sumber iklan di aplikasi bawaan).",
        "com.xiaomi.mipicks" to "GetApps / app store MIUI, sering kirim notifikasi promo.",
        "com.xiaomi.glgm" to "Game center Xiaomi, jarang dipakai kebanyakan user.",
        "com.miui.cloudbackup" to "Cloud backup MIUI (lewati bila sudah pakai Google Backup).",
        "com.miui.daemon" to "Daemon background MIUI, berkontribusi ke pemakaian RAM & baterai.",
        "com.xiaomi.joyose" to "Pembatas FPS/performa game bawaan MIUI (menghambat performa gaming).",

        // Oppo / Realme / OnePlus (ColorOS/Realme UI)
        "com.heytap.market" to "App store HeyTap/Oppo, duplikat dari Play Store.",
        "com.heytap.cloud" to "Cloud backup HeyTap (lewati bila tidak dipakai).",
        "com.coloros.gallery3d.action" to "Komponen tambahan galeri ColorOS, jarang krusial.",
        "com.oppo.market" to "App store Oppo, duplikat dari Play Store.",
        "com.coloros.assistantscreen" to "Smart/App Drawer tambahan ColorOS.",

        // Vivo (Funtouch/OriginOS)
        "com.vivo.appstore" to "App store Vivo, duplikat dari Play Store.",
        "com.vivo.agent" to "Asisten suara Vivo yang jalan di background.",
        "com.vivo.gamewatch" to "Pembatas performa game bawaan Vivo.",

        // Samsung (One UI)
        "com.samsung.android.game.gos" to "Game Optimizing Service Samsung, bisa menurunkan performa game.",
        "com.sec.android.app.game.gametools" to "Game Tools Samsung, background overlay tambahan.",
        "com.samsung.android.bixby.agent" to "Asisten Bixby, jalan di background bila jarang dipakai.",
        "com.samsung.android.app.spage" to "Samsung Free / halaman berita di home screen.",

        // Umum lintas-vendor
        "com.facebook.appmanager" to "Facebook App Manager, mengupdate layanan Facebook di background walau FB tidak terpasang.",
        "com.facebook.services" to "Facebook Services, berjalan di background untuk sinkronisasi.",
        "com.facebook.system" to "Facebook System, komponen background Facebook bawaan.",
        "com.google.android.apps.tachyon" to "Google Duo/Meet bawaan pabrik, jarang dipakai bila sudah ada WhatsApp.",
        "com.android.chrome" to "Browser Chrome bawaan (nonaktifkan hanya bila sudah pakai browser lain)."
    )

    fun infoFor(packageName: String): String? = ENTRIES[packageName]
}
