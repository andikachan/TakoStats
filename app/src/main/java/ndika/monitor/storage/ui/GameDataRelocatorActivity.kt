package ndika.monitor.storage.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import ndika.monitor.storage.model.CleanupItem
import ndika.monitor.storage.model.CleanupRisk
import ndika.monitor.storage.model.StorageWarningLevel
import ndika.monitor.storage.model.formatBytesHuman
import ndika.monitor.storage.presentation.StorageCleanerUiState
import ndika.monitor.storage.presentation.StorageCleanerViewModel

/**
 * Layar "Storage Cleaner": menampilkan kondisi storage saat ini, rekomendasi apa saja
 * yang aman dihapus beserta estimasi ukurannya, dan tombol untuk membersihkannya.
 *
 * Dibuat sepenuhnya secara programatik (tanpa XML layout) karena folder res/ belum
 * ada di proyek ini; silakan pindahkan ke layout XML + ViewBinding bila sudah tersedia,
 * mengikuti pola GameBoosterActivity.
 */
class GameDataRelocatorActivity : AppCompatActivity() {

    private val viewModel: StorageCleanerViewModel by viewModels()

    private lateinit var tvUsageSummary: TextView
    private lateinit var tvWarning: TextView
    private lateinit var progressStorage: ProgressBar
    private lateinit var btnGrantShizuku: Button
    private lateinit var listContainer: LinearLayout
    private lateinit var tvSelectedSize: TextView
    private lateinit var btnClean: Button
    private lateinit var btnRescan: Button
    private lateinit var progressBusy: ProgressBar
    private lateinit var tvBusyMessage: TextView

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
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        scroll.addView(root)

        root.addView(TextView(this).apply {
            text = "Storage Cleaner"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Bersihkan cache & file sisa supaya storage tidak cepat penuh."
            setPadding(0, dp(4), 0, dp(16))
        })

        progressStorage = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14))
        }
        root.addView(progressStorage)

        tvUsageSummary = TextView(this).apply { setPadding(0, dp(6), 0, 0) }
        root.addView(tvUsageSummary)

        tvWarning = TextView(this).apply {
            setPadding(0, dp(6), 0, dp(12))
            setTypeface(typeface, Typeface.BOLD)
        }
        root.addView(tvWarning)

        btnGrantShizuku = Button(this).apply {
            text = "Izinkan Akses Shizuku"
            visibility = View.GONE
            setOnClickListener {
                Toast.makeText(
                    this@GameDataRelocatorActivity,
                    "Buka aplikasi Shizuku dan berikan izin, lalu kembali ke sini.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        root.addView(btnGrantShizuku)

        root.addView(TextView(this).apply {
            text = "Rekomendasi Pembersihan"
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(8))
        })

        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listContainer)

        progressBusy = ProgressBar(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER; topMargin = dp(16) }
        }
        root.addView(progressBusy)

        tvBusyMessage = TextView(this).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(4))
        }
        root.addView(tvBusyMessage)

        tvSelectedSize = TextView(this).apply {
            setPadding(0, dp(16), 0, dp(8))
            setTypeface(typeface, Typeface.BOLD)
        }
        root.addView(tvSelectedSize)

        val buttonRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRescan = Button(this).apply {
            text = "Pindai Ulang"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { viewModel.scan() }
        }
        btnClean = Button(this).apply {
            text = "Bersihkan yang Dipilih"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
            }
            setOnClickListener { confirmAndClean() }
        }
        buttonRow.addView(btnRescan)
        buttonRow.addView(btnClean)
        root.addView(buttonRow)

        return scroll
    }

    private fun confirmAndClean() {
        // Konfirmasi sederhana sebelum menghapus, supaya user tahu persis apa yang akan hilang.
        val state = viewModel.uiState.value
        val selectedCount = state.selectedCategories.size
        if (selectedCount == 0) {
            Toast.makeText(this, "Pilih minimal satu kategori dulu.", Toast.LENGTH_SHORT).show()
            return
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Bersihkan storage?")
            .setMessage(
                "Akan menghapus $selectedCount kategori file, memperkirakan ${formatBytesHuman(state.selectedSizeBytes)} ruang kembali.\n\n" +
                    "Hanya cache & file sisa yang dihapus — data login, save game, dan foto/video tidak terpengaruh."
            )
            .setPositiveButton("Bersihkan") { _, _ -> viewModel.cleanSelected() }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state -> render(state) }
            }
        }
    }

    private fun render(state: StorageCleanerUiState) {
        btnGrantShizuku.visibility = if (state.isShizukuReady) View.GONE else View.VISIBLE

        state.snapshot?.let { snapshot ->
            progressStorage.progress = snapshot.usedPercent
            progressStorage.progressTintList = android.content.res.ColorStateList.valueOf(colorForWarning(state.warningLevel))
            tvUsageSummary.text = "${formatBytesHuman(snapshot.usedBytes)} terpakai dari ${formatBytesHuman(snapshot.totalBytes)} " +
                "(sisa ${formatBytesHuman(snapshot.freeBytes)}, ${snapshot.freePercent}% kosong)"
        }

        tvWarning.text = state.warningLevel.message
        tvWarning.setTextColor(colorForWarning(state.warningLevel))

        progressBusy.visibility = if (state.isBusy) View.VISIBLE else View.GONE
        tvBusyMessage.visibility = if (state.isBusy) View.VISIBLE else View.GONE
        tvBusyMessage.text = state.statusMessage ?: ""
        btnClean.isEnabled = !state.isBusy
        btnRescan.isEnabled = !state.isBusy

        tvSelectedSize.text = "Total dipilih: ${formatBytesHuman(state.selectedSizeBytes)}"

        renderRecommendations(state)

        if (!state.errorMessage.isNullOrBlank()) {
            Toast.makeText(this, state.errorMessage, Toast.LENGTH_LONG).show()
        }
        if (state.progress is ndika.monitor.storage.model.StorageOpProgress.Cleaned) {
            Toast.makeText(
                this,
                "Berhasil membebaskan ${formatBytesHuman(state.progress.freedBytes)}!",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun renderRecommendations(state: StorageCleanerUiState) {
        listContainer.removeAllViews()
        for (item in state.recommendations) {
            listContainer.addView(buildRecommendationRow(item, item.category in state.selectedCategories))
        }
    }

    private fun buildRecommendationRow(item: CleanupItem, isChecked: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
        }

        val checkBox = CheckBox(this).apply {
            this.isChecked = isChecked
            setOnCheckedChangeListener { _, checked -> viewModel.toggleCategory(item.category, checked) }
        }
        row.addView(checkBox)

        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
            }
        }

        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        titleRow.addView(TextView(this).apply {
            text = item.title
            setTypeface(typeface, Typeface.BOLD)
        })
        titleRow.addView(TextView(this).apply {
            text = "  •  ${if (item.risk == CleanupRisk.AMAN) "Aman" else "Perhatian"}"
            setTextColor(if (item.risk == CleanupRisk.AMAN) Color.parseColor("#2E7D32") else Color.parseColor("#E65100"))
        })
        textColumn.addView(titleRow)

        textColumn.addView(TextView(this).apply {
            text = item.description
            textSize = 13f
        })

        textColumn.addView(TextView(this).apply {
            text = "Estimasi: ${formatBytesHuman(item.estimatedSizeBytes)}"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(2), 0, 0)
        })

        row.addView(textColumn)
        return row
    }

    private fun colorForWarning(level: StorageWarningLevel): Int = when (level) {
        StorageWarningLevel.NORMAL -> Color.parseColor("#2E7D32")
        StorageWarningLevel.WASPADA -> Color.parseColor("#E65100")
        StorageWarningLevel.KRITIS -> Color.parseColor("#D32F2F")
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, GameDataRelocatorActivity::class.java))
        }
    }
}
