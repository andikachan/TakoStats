package ndika.monitor.debloat.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import ndika.monitor.debloat.model.DebloatRisk
import ndika.monitor.debloat.model.SystemAppInfo
import ndika.monitor.debloat.presentation.SystemDebloatUiState
import ndika.monitor.debloat.presentation.SystemDebloatViewModel

/**
 * Layar "Hapus/Nonaktifkan App Sistem (Debloat)". Dibuat programatik (tanpa XML layout),
 * konsisten dengan GameDataRelocatorActivity di modul storage.
 *
 * CATATAN KEAMANAN: layar ini tidak pernah menyentuh file APK di /system. Tombol "Nonaktifkan"
 * dan "Uninstall" memakai `pm disable-user` / `pm uninstall --user 0` yang reversibel, bukan
 * menghapus file dari partisi sistem — lihat DebloatModels.kt untuk detailnya.
 */
class SystemDebloatActivity : AppCompatActivity() {

    private val viewModel: SystemDebloatViewModel by viewModels()

    private lateinit var tvWarning: TextView
    private lateinit var edtSearch: EditText
    private lateinit var chkOnlyBloatware: CheckBox
    private lateinit var listContainer: LinearLayout
    private lateinit var progressLoading: ProgressBar
    private lateinit var btnRescan: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildRootView())
        observeViewModel()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStatus()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun buildRootView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(8))
        }

        root.addView(TextView(this).apply {
            text = "Hapus / Nonaktifkan App Sistem"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
        })

        tvWarning = TextView(this).apply {
            text = "File APK asli di sistem TIDAK dihapus (aman, tidak berisiko bootloop). " +
                "App yang dinonaktifkan langsung berhenti total: tidak lagi muncul, tidak lagi jalan di background, " +
                "dan tidak lagi makan RAM — 100% bisa dipulihkan kapan saja."
            textSize = 13f
            setPadding(0, dp(6), 0, dp(12))
        }
        root.addView(tvWarning)

        edtSearch = EditText(this).apply {
            hint = "Cari nama aplikasi / package..."
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    viewModel.setSearchQuery(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        root.addView(edtSearch)

        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        chkOnlyBloatware = CheckBox(this).apply {
            text = "Tampilkan hanya rekomendasi bloatware"
            isChecked = true
            setOnCheckedChangeListener { _, checked -> viewModel.setShowOnlyBloatware(checked) }
        }
        btnRescan = Button(this).apply {
            text = "Pindai Ulang"
            setOnClickListener { viewModel.scan() }
        }
        filterRow.addView(chkOnlyBloatware, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        filterRow.addView(btnRescan)
        root.addView(filterRow)

        progressLoading = ProgressBar(this).apply { visibility = View.GONE }
        root.addView(progressLoading)

        val scroll = ScrollView(this)
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listContainer)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        return root
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state -> render(state) }
            }
        }
    }

    private fun render(state: SystemDebloatUiState) {
        progressLoading.visibility = if (state.isLoading) View.VISIBLE else View.GONE
        btnRescan.isEnabled = !state.isLoading

        if (!state.errorMessage.isNullOrBlank()) {
            Toast.makeText(this, state.errorMessage, Toast.LENGTH_LONG).show()
        }
        if (!state.statusMessage.isNullOrBlank()) {
            Toast.makeText(this, state.statusMessage, Toast.LENGTH_SHORT).show()
        }

        listContainer.removeAllViews()
        if (!state.isShizukuReady) {
            listContainer.addView(TextView(this).apply {
                text = "Izin Shizuku belum aktif. Buka Shizuku dan berikan izin untuk mulai menonaktifkan app sistem."
                setPadding(0, dp(8), 0, dp(8))
            })
        }
        for (app in state.filteredApps) {
            listContainer.addView(buildAppRow(app, isBusy = state.isBusyPackage == app.packageName))
        }
        if (state.filteredApps.isEmpty() && !state.isLoading) {
            listContainer.addView(TextView(this).apply {
                text = "Tidak ada hasil. Coba matikan filter \"hanya rekomendasi\" untuk melihat semua app sistem."
                setPadding(0, dp(16), 0, 0)
            })
        }
    }

    private fun buildAppRow(app: SystemAppInfo, isBusy: Boolean): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(Color.parseColor("#F2F2F2"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        titleRow.addView(TextView(this).apply {
            text = app.appName
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        titleRow.addView(TextView(this).apply {
            text = riskLabel(app.risk)
            setTextColor(riskColor(app.risk))
            setTypeface(typeface, Typeface.BOLD)
        })
        card.addView(titleRow)

        card.addView(TextView(this).apply {
            text = app.packageName
            textSize = 12f
            setTextColor(Color.parseColor("#666666"))
        })
        card.addView(TextView(this).apply {
            text = app.reasonNote
            textSize = 13f
            setPadding(0, dp(4), 0, dp(4))
        })

        val statusText = buildString {
            append(if (app.isCurrentlyEnabled) "Status: Aktif" else "Status: Dinonaktifkan")
            if (app.isRunningNow) append(" • Sedang berjalan sekarang")
        }
        card.addView(TextView(this).apply {
            text = statusText
            textSize = 12f
        })

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }

        if (app.risk == DebloatRisk.DILINDUNGI) {
            actionRow.addView(TextView(this).apply {
                text = "Dilindungi — tidak bisa dinonaktifkan/uninstall demi keamanan sistem."
                textSize = 12f
                setTextColor(Color.parseColor("#D32F2F"))
            })
        } else if (isBusy) {
            actionRow.addView(ProgressBar(this))
        } else if (app.isCurrentlyEnabled) {
            actionRow.addView(Button(this).apply {
                text = "Nonaktifkan"
                setOnClickListener { confirmAction(app, isUninstall = false) }
            })
            actionRow.addView(Button(this).apply {
                text = "Uninstall"
                setOnClickListener { confirmAction(app, isUninstall = true) }
            })
        } else {
            actionRow.addView(Button(this).apply {
                text = "Pulihkan"
                setOnClickListener { viewModel.restoreApp(app.packageName) }
            })
        }
        card.addView(actionRow)

        return card
    }

    private fun confirmAction(app: SystemAppInfo, isUninstall: Boolean) {
        val actionLabel = if (isUninstall) "Uninstall (untuk user ini)" else "Nonaktifkan"
        val extraNote = if (isUninstall) {
            "\n\nCatatan: di sebagian HP, memulihkan app yang di-uninstall butuh factory reset. " +
                "Kalau ragu, pakai \"Nonaktifkan\" saja — efeknya sama (app berhenti total) tapi 100% gampang dipulihkan."
        } else ""

        AlertDialog.Builder(this)
            .setTitle("$actionLabel ${app.appName}?")
            .setMessage("File APK asli tidak akan dihapus dari sistem. App ini akan berhenti total dan tidak lagi makan RAM.$extraNote")
            .setPositiveButton(actionLabel) { _, _ ->
                if (isUninstall) viewModel.uninstallForCurrentUser(app.packageName)
                else viewModel.disableApp(app.packageName)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun riskLabel(risk: DebloatRisk): String = when (risk) {
        DebloatRisk.AMAN -> "Aman"
        DebloatRisk.PERHATIAN -> "Perhatian"
        DebloatRisk.DILINDUNGI -> "Dilindungi"
    }

    private fun riskColor(risk: DebloatRisk): Int = when (risk) {
        DebloatRisk.AMAN -> Color.parseColor("#2E7D32")
        DebloatRisk.PERHATIAN -> Color.parseColor("#E65100")
        DebloatRisk.DILINDUNGI -> Color.parseColor("#9E9E9E")
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, SystemDebloatActivity::class.java))
        }
    }
}
