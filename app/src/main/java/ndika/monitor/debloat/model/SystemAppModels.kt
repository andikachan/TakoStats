package ndika.monitor.debloat.model

import android.graphics.drawable.Drawable

/**
 * How risky it is to remove/disable a given package. Only [SAFE] entries are
 * marked "Recommended to remove" in the UI — [CAUTION] still shows a reason
 * but asks the user to double-check, and [RISKY] (or unknown apps) are left
 * entirely to the user's judgement with an explicit warning.
 */
enum class RemovalRisk {
    SAFE,
    CAUTION,
    RISKY
}

/** Current install state of a package for the *current* Android user. */
enum class AppUserState {
    ENABLED,
    DISABLED,
    UNINSTALLED_FOR_USER
}

data class BloatwareInfo(
    val reason: String,
    val risk: RemovalRisk,
    val category: String
)

data class SystemAppEntry(
    val packageName: String,
    val appName: String,
    val icon: Drawable?,
    val isSystemApp: Boolean,
    val isUpdatedSystemApp: Boolean,
    val sizeBytes: Long,
    val state: AppUserState,
    val bloatwareInfo: BloatwareInfo?
) {
    val isRecommended: Boolean
        get() = bloatwareInfo?.risk == RemovalRisk.SAFE

    val effectiveRisk: RemovalRisk
        get() = bloatwareInfo?.risk ?: RemovalRisk.RISKY
}

/**
 * Curated list of packages commonly found on Indonesian Android phones
 * (stock Google/AOSP, Samsung One UI, Xiaomi/Redmi/Poco HyperOS-MIUI,
 * Oppo/Realme ColorOS, Vivo Funtouch, and typical carrier bloat) that are
 * generally safe to uninstall-for-user or disable because they duplicate
 * functionality the user already has elsewhere, run background sync/ads
 * services, or are rarely used push/promo apps. This is reference data to
 * help the user decide — it is not a list this app has verified against
 * their specific device, so the UI still asks for confirmation every time.
 */
object BloatwareCatalog {

    val KNOWN_BLOATWARE: Map<String, BloatwareInfo> = buildMap {
        fun add(pkg: String, reason: String, risk: RemovalRisk, category: String) {
            put(pkg, BloatwareInfo(reason, risk, category))
        }

        // ---- Samsung One UI bloat ----
        add("com.samsung.android.game.gos", "Pembatas FPS/performa Samsung yang justru menurunkan performa game.", RemovalRisk.SAFE, "Samsung")
        add("com.sec.android.app.game.gametools", "Overlay Game Tools Samsung, duplikat dengan Game Booster ini.", RemovalRisk.SAFE, "Samsung")
        add("com.samsung.android.bixby.agent", "Asisten suara Bixby, jarang dipakai jika sudah pakai Google Assistant.", RemovalRisk.SAFE, "Samsung")
        add("com.samsung.android.bixby.wakeup", "Layanan latar belakang untuk mendeteksi \"Hi Bixby\".", RemovalRisk.SAFE, "Samsung")
        add("com.samsung.android.app.spage", "Samsung Free / halaman panel samping, sinkron berita di latar belakang.", RemovalRisk.SAFE, "Samsung")
        add("com.samsung.android.visionintelligence", "Bixby Vision, fitur pindai gambar yang jarang dipakai.", RemovalRisk.CAUTION, "Samsung")
        add("com.samsung.android.da.daagent", "Layanan diagnostik berjalan latar belakang.", RemovalRisk.CAUTION, "Samsung")
        add("com.samsung.android.kidsinstaller", "Samsung Kids, tidak relevan jika tidak digunakan.", RemovalRisk.SAFE, "Samsung")
        add("com.samsung.android.oneconnect", "SmartThings, hanya perlu jika punya perangkat smart home Samsung.", RemovalRisk.CAUTION, "Samsung")

        // ---- Xiaomi / Redmi / Poco (MIUI / HyperOS) ----
        add("com.xiaomi.joyose", "Joyose, pembatas thermal/FPS Xiaomi yang membatasi performa game.", RemovalRisk.SAFE, "Xiaomi")
        add("com.miui.msa.global", "MSA (Mi Ad Service), layanan iklan sistem MIUI.", RemovalRisk.SAFE, "Xiaomi")
        add("com.miui.analytics", "Pengumpul data analitik & iklan MIUI di latar belakang.", RemovalRisk.SAFE, "Xiaomi")
        add("com.xiaomi.mipicks", "GetApps / Mi Apps, toko aplikasi pihak ketiga MIUI.", RemovalRisk.SAFE, "Xiaomi")
        add("com.miui.cleanmaster", "Security/Cleaner bawaan MIUI, sering notifikasi & jalan latar belakang.", RemovalRisk.CAUTION, "Xiaomi")
        add("com.miui.systemAdSolution", "Modul iklan sistem MIUI.", RemovalRisk.SAFE, "Xiaomi")
        add("com.miui.daemon", "Daemon statistik penggunaan baterai & performa MIUI.", RemovalRisk.CAUTION, "Xiaomi")
        add("com.miui.vipaccount", "Mi VIP, akun member promosi Xiaomi.", RemovalRisk.SAFE, "Xiaomi")
        add("com.xiaomi.glgm", "Game Center Xiaomi, duplikat Game Booster ini.", RemovalRisk.SAFE, "Xiaomi")

        // ---- Oppo / Realme (ColorOS / Realme UI) ----
        add("com.oplus.games", "Game Space Oppo/Realme, membatasi FPS & menjalankan layanan latar belakang.", RemovalRisk.SAFE, "Oppo/Realme")
        add("com.heytap.market", "App Market / toko aplikasi pihak ketiga Oppo/Realme.", RemovalRisk.SAFE, "Oppo/Realme")
        add("com.heytap.browser", "Browser bawaan Heytap, duplikat jika sudah pakai Chrome.", RemovalRisk.SAFE, "Oppo/Realme")
        add("com.coloros.gamespaceui", "UI Game Space ColorOS, duplikat Game Booster ini.", RemovalRisk.SAFE, "Oppo/Realme")
        add("com.heytap.pictorial", "Wallpaper iklan di layar kunci (lockscreen magazine ads).", RemovalRisk.SAFE, "Oppo/Realme")
        add("com.coloros.assistantscreen", "Smart Assistant/App Drawer tambahan, duplikat launcher.", RemovalRisk.CAUTION, "Oppo/Realme")

        // ---- Vivo (Funtouch / OriginOS) ----
        add("com.vivo.gamewatch", "Game Watch Vivo, pembatas performa game.", RemovalRisk.SAFE, "Vivo")
        add("com.vivo.appstore", "Toko aplikasi pihak ketiga Vivo (vivo App Store).", RemovalRisk.SAFE, "Vivo")
        add("com.vivo.browser", "Browser bawaan Vivo, duplikat jika sudah pakai Chrome.", RemovalRisk.SAFE, "Vivo")
        add("com.vivo.abe", "Vivo Application Behavior Engine, pembatas latar belakang agresif.", RemovalRisk.CAUTION, "Vivo")
        add("com.vivo.assistant", "Jovi Smart Scene / asisten Vivo, sinkron data latar belakang.", RemovalRisk.CAUTION, "Vivo")

        // ---- Generic Google/AOSP apps often unused ----
        add("com.google.android.apps.tachyon", "Google Duo/Meet versi lama, duplikat jika sudah pakai WhatsApp/Meet utama.", RemovalRisk.CAUTION, "Google")
        add("com.google.android.videos", "Google TV / Movies & TV, duplikat jika tidak pernah beli film di Play.", RemovalRisk.SAFE, "Google")
        add("com.google.android.apps.magazines", "Google News, bisa diganti aplikasi berita lain.", RemovalRisk.SAFE, "Google")
        add("com.google.android.apps.podcasts", "Google Podcasts, duplikat jika pakai Spotify.", RemovalRisk.SAFE, "Google")
        add("com.google.android.markup", "Markup (alat edit screenshot), jarang dipakai langsung.", RemovalRisk.CAUTION, "Google")
        add("com.google.android.apps.wellbeing", "Digital Wellbeing, aman dinonaktifkan jika tidak dipakai (bukan dihapus).", RemovalRisk.CAUTION, "Google")

        // ---- Facebook system-bundled services (common OEM preload) ----
        add("com.facebook.appmanager", "Facebook App Manager, pembaru latar belakang untuk app Facebook sistem.", RemovalRisk.SAFE, "Facebook")
        add("com.facebook.services", "Facebook Services, sinkron data latar belakang untuk integrasi sistem.", RemovalRisk.SAFE, "Facebook")
        add("com.facebook.system", "Facebook System App, biasanya preload tanpa diminta pengguna.", RemovalRisk.SAFE, "Facebook")

        // ---- Carrier / regional bloat (common in Indonesia) ----
        add("com.telkomsel.nmaxu", "Aplikasi bundel operator Telkomsel (MyTelkomsel varian), jarang dipakai jika sudah ada aplikasi resmi.", RemovalRisk.CAUTION, "Carrier")
        add("com.indosat.smartphone", "Aplikasi bundel operator Indosat bawaan pabrik.", RemovalRisk.CAUTION, "Carrier")
        add("com.my.xl", "Aplikasi bundel operator XL bawaan pabrik.", RemovalRisk.CAUTION, "Carrier")

        // ---- Core system packages: explicitly marked RISKY so the UI warns loudly ----
        add("android", "Android System inti — JANGAN dihapus/nonaktifkan, perangkat bisa tidak bisa boot.", RemovalRisk.RISKY, "Core System")
        add("com.android.systemui", "System UI (status bar, navigasi) — menghapusnya akan mematikan tampilan Android.", RemovalRisk.RISKY, "Core System")
        add("com.android.phone", "Layanan telepon inti — menghapusnya akan mematikan fungsi telepon/SIM.", RemovalRisk.RISKY, "Core System")
        add("com.android.providers.telephony", "Penyedia data SMS/APN — jangan dihapus.", RemovalRisk.RISKY, "Core System")
        add("com.android.bluetooth", "Stack Bluetooth sistem — jangan dihapus.", RemovalRisk.RISKY, "Core System")
        add("com.android.nfc", "Stack NFC sistem — jangan dihapus jika memakai NFC/pembayaran.", RemovalRisk.RISKY, "Core System")
        add("com.google.android.gms", "Google Play Services — menghapusnya akan merusak hampir semua aplikasi Google & notifikasi.", RemovalRisk.RISKY, "Core System")
        add("com.google.android.gsf", "Google Services Framework — inti layanan akun Google.", RemovalRisk.RISKY, "Core System")
        add("com.android.vending", "Google Play Store — jangan dihapus kecuali tahu risikonya.", RemovalRisk.RISKY, "Core System")
        add("com.android.settings", "Aplikasi Pengaturan sistem — jangan dihapus.", RemovalRisk.RISKY, "Core System")
        add("com.android.launcher3", "Launcher/home screen sistem — menghapusnya bisa membuat tanpa home screen.", RemovalRisk.RISKY, "Core System")
    }

    fun lookup(packageName: String): BloatwareInfo? = KNOWN_BLOATWARE[packageName]
}
