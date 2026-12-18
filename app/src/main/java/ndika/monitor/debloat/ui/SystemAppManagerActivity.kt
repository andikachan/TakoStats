package ndika.monitor.debloat.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import ndika.monitor.R
import ndika.monitor.databinding.ActivitySystemAppManagerBinding
import ndika.monitor.databinding.ItemSystemAppBinding
import ndika.monitor.debloat.model.AppUserState
import ndika.monitor.debloat.model.RemovalRisk
import ndika.monitor.debloat.model.SystemAppEntry
import ndika.monitor.debloat.presentation.AppFilter
import ndika.monitor.debloat.presentation.SystemAppManagerViewModel
import ndika.monitor.shizuku.ShizukuManager
import ndika.monitor.storage.StorageManager

class SystemAppManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySystemAppManagerBinding
    private val viewModel: SystemAppManagerViewModel by viewModels()
    private lateinit var adapter: SystemAppAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySystemAppManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupRecyclerView()
        setupFilters()
        setupSearch()
        observeViewModel()

        binding.btnGrantShizuku.setOnClickListener {
            ShizukuManager.requestPermission(SHIZUKU_REQ_CODE)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadApps()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun setupRecyclerView() {
        adapter = SystemAppAdapter(
            onUninstall = ::confirmUninstall,
            onDisable = ::confirmDisable,
            onEnable = { app -> viewModel.enableApp(app.packageName, app.appName) },
            onRestore = { app -> viewModel.restoreApp(app.packageName, app.appName) }
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
    }

    private fun setupFilters() {
        binding.chipRecommended.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) viewModel.setFilter(AppFilter.RECOMMENDED)
        }
        binding.chipAll.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) viewModel.setFilter(AppFilter.ALL)
        }
    }

    private fun setupSearch() {
        binding.searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean = false
            override fun onQueryTextChange(newText: String?): Boolean {
                viewModel.setSearchQuery(newText ?: "")
                return true
            }
        })
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    binding.cardShizukuBanner.visibility = if (state.isShizukuReady) View.GONE else View.VISIBLE
                    binding.progressBar.visibility = if (state.isLoading) View.VISIBLE else View.GONE

                    val visible = state.visibleApps
                    adapter.submitList(visible)
                    binding.textEmpty.visibility = if (!state.isLoading && visible.isEmpty()) View.VISIBLE else View.GONE

                    if (state.filter == AppFilter.RECOMMENDED && state.totalReclaimableBytes > 0) {
                        binding.textReclaimable.visibility = View.VISIBLE
                        binding.textReclaimable.text = "Potential space to reclaim: ${StorageManager.formatFileSize(state.totalReclaimableBytes)}"
                    } else {
                        binding.textReclaimable.visibility = View.GONE
                    }

                    if (!state.statusMessage.isNullOrBlank()) {
                        Toast.makeText(this@SystemAppManagerActivity, state.statusMessage, Toast.LENGTH_SHORT).show()
                        viewModel.consumeMessages()
                    }
                    if (!state.errorMessage.isNullOrBlank()) {
                        Snackbar.make(binding.root, state.errorMessage, Snackbar.LENGTH_LONG).show()
                        viewModel.consumeMessages()
                    }
                }
            }
        }
    }

    private fun confirmUninstall(app: SystemAppEntry) {
        val riskNote = when (app.effectiveRisk) {
            RemovalRisk.RISKY -> "\n\n⚠️ This looks like a core system component. Removing it may break your phone."
            RemovalRisk.CAUTION -> "\n\n⚠️ Double-check you don't rely on this app before continuing."
            RemovalRisk.SAFE -> ""
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.confirm_uninstall_title))
            .setMessage(getString(R.string.confirm_uninstall_message, app.appName) + riskNote)
            .setPositiveButton(R.string.action_uninstall) { _, _ -> viewModel.uninstallApp(app.packageName, app.appName) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDisable(app: SystemAppEntry) {
        val riskNote = when (app.effectiveRisk) {
            RemovalRisk.RISKY -> "\n\n⚠️ This looks like a core system component. Disabling it may break your phone."
            RemovalRisk.CAUTION -> "\n\n⚠️ Double-check you don't rely on this app before continuing."
            RemovalRisk.SAFE -> ""
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.confirm_disable_title))
            .setMessage(getString(R.string.confirm_disable_message, app.appName) + riskNote)
            .setPositiveButton(R.string.action_disable) { _, _ -> viewModel.disableApp(app.packageName, app.appName) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private class SystemAppAdapter(
        private val onUninstall: (SystemAppEntry) -> Unit,
        private val onDisable: (SystemAppEntry) -> Unit,
        private val onEnable: (SystemAppEntry) -> Unit,
        private val onRestore: (SystemAppEntry) -> Unit
    ) : RecyclerView.Adapter<SystemAppAdapter.ViewHolder>() {

        private val items = mutableListOf<SystemAppEntry>()

        fun submitList(newItems: List<SystemAppEntry>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        class ViewHolder(val binding: ItemSystemAppBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val itemBinding = ItemSystemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return ViewHolder(itemBinding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            val b = holder.binding

            b.textAppName.text = item.appName
            b.textPackageName.text = item.packageName
            if (item.icon != null) {
                b.imgAppIcon.setImageDrawable(item.icon)
            } else {
                b.imgAppIcon.setImageResource(R.drawable.ic_apps_24)
            }
            b.textAppSize.text = if (item.sizeBytes > 0) StorageManager.formatFileSize(item.sizeBytes) else "—"

            val (badgeText, badgeColor) = when {
                item.state == AppUserState.UNINSTALLED_FOR_USER -> b.root.context.getString(R.string.badge_uninstalled) to "#616161"
                item.state == AppUserState.DISABLED -> b.root.context.getString(R.string.badge_disabled) to "#616161"
                item.isRecommended -> b.root.context.getString(R.string.badge_recommended) to "#2E7D32"
                item.effectiveRisk == RemovalRisk.CAUTION -> b.root.context.getString(R.string.badge_caution) to "#F9A825"
                item.effectiveRisk == RemovalRisk.RISKY -> b.root.context.getString(R.string.badge_risky) to "#C62828"
                else -> b.root.context.getString(R.string.badge_caution) to "#F9A825"
            }
            b.textBadge.text = badgeText
            b.textBadge.setBackgroundColor(android.graphics.Color.parseColor(badgeColor))

            b.textReason.text = item.bloatwareInfo?.reason
                ?: "No specific info for this package — review carefully, it may be required by your device."
            b.textReason.visibility = View.VISIBLE

            when (item.state) {
                AppUserState.UNINSTALLED_FOR_USER -> {
                    b.btnDisable.visibility = View.GONE
                    b.btnUninstall.text = b.root.context.getString(R.string.action_restore)
                    b.btnUninstall.setOnClickListener { onRestore(item) }
                }
                AppUserState.DISABLED -> {
                    b.btnDisable.text = b.root.context.getString(R.string.action_enable)
                    b.btnDisable.setOnClickListener { onEnable(item) }
                    b.btnUninstall.text = b.root.context.getString(R.string.action_uninstall)
                    b.btnUninstall.setOnClickListener { onUninstall(item) }
                    b.btnDisable.visibility = View.VISIBLE
                }
                AppUserState.ENABLED -> {
                    b.btnDisable.text = b.root.context.getString(R.string.action_disable)
                    b.btnDisable.setOnClickListener { onDisable(item) }
                    b.btnUninstall.text = b.root.context.getString(R.string.action_uninstall)
                    b.btnUninstall.setOnClickListener { onUninstall(item) }
                    b.btnDisable.visibility = View.VISIBLE
                }
            }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        private const val SHIZUKU_REQ_CODE = 1002

        fun start(context: Context) {
            context.startActivity(Intent(context, SystemAppManagerActivity::class.java))
        }
    }
}
