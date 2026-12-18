package ndika.monitor.booster.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ndika.monitor.databinding.ActivityKeepAliveAppsBinding
import ndika.monitor.databinding.ItemAppKeepaliveBinding
import ndika.monitor.util.PreferenceManager
import ndika.monitor.util.VpnPackageDetector

/**
 * Lets the user pick which apps must always stay alive (never force-stopped)
 * when Game Booster closes background apps before launching a game.
 *
 * VPN apps are detected automatically and always protected, shown here with
 * a "VPN" badge and a locked, always-checked checkbox so the user can see
 * why their VPN won't disconnect anymore, even without adding it manually.
 */
class KeepAliveAppsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityKeepAliveAppsBinding
    private lateinit var preferenceManager: PreferenceManager
    private val appList = mutableListOf<AppItem>()
    private var filteredList = mutableListOf<AppItem>()
    private lateinit var adapter: AppAdapter

    data class AppItem(
        val name: String,
        val packageName: String,
        val icon: Drawable?,
        var isKeptAlive: Boolean,
        val isAutoVpnProtected: Boolean
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityKeepAliveAppsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferenceManager = PreferenceManager(this)

        setupToolbar()
        setupRecyclerView()
        setupSearch()
        loadInstalledApps()
    }

    private fun setupToolbar() {
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun setupRecyclerView() {
        adapter = AppAdapter()
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
    }

    private fun setupSearch() {
        binding.searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean = false

            override fun onQueryTextChange(newText: String?): Boolean {
                filterApps(newText ?: "")
                return true
            }
        })
    }

    private fun filterApps(query: String) {
        val q = query.trim().lowercase()
        filteredList = if (q.isEmpty()) {
            ArrayList(appList)
        } else {
            appList.filter {
                it.name.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }.toMutableList()
        }
        adapter.notifyDataSetChanged()
    }

    private fun loadInstalledApps() {
        binding.progressBar.visibility = View.VISIBLE
        val savedKeepAlive = preferenceManager.keepAliveApps

        lifecycleScope.launch(Dispatchers.IO) {
            val pm = packageManager
            val vpnPackages = VpnPackageDetector.detectInstalledVpnPackages(this@KeepAliveAppsActivity)
            val installed = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
            }
            val items = mutableListOf<AppItem>()

            for (app in installed) {
                if (app.packageName == packageName) continue
                val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val launchIntent = pm.getLaunchIntentForPackage(app.packageName)
                val isVpn = vpnPackages.contains(app.packageName)
                // Keep the list focused on launchable apps (plus any detected VPN,
                // since some VPN apps only expose a background service, no launcher).
                if (isSystem && launchIntent == null && !isVpn) continue

                val label = pm.getApplicationLabel(app).toString()
                val icon = try { pm.getApplicationIcon(app) } catch (_: Exception) { null }
                val isKeptAlive = isVpn || savedKeepAlive.contains(app.packageName)

                items.add(AppItem(label, app.packageName, icon, isKeptAlive, isVpn))
            }

            // VPN apps and manually-kept apps float to the top for visibility
            items.sortWith(
                compareByDescending<AppItem> { it.isAutoVpnProtected }
                    .thenByDescending { it.isKeptAlive }
                    .thenBy { it.name.lowercase() }
            )

            withContext(Dispatchers.Main) {
                appList.clear()
                appList.addAll(items)
                filteredList = ArrayList(appList)
                adapter.notifyDataSetChanged()
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    inner class AppAdapter : RecyclerView.Adapter<AppAdapter.ViewHolder>() {

        inner class ViewHolder(val binding: ItemAppKeepaliveBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val itemBinding = ItemAppKeepaliveBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return ViewHolder(itemBinding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = filteredList[position]
            holder.binding.textAppName.text = item.name
            holder.binding.textPackageName.text = item.packageName
            if (item.icon != null) {
                holder.binding.imgAppIcon.setImageDrawable(item.icon)
            }
            holder.binding.textVpnBadge.visibility = if (item.isAutoVpnProtected) View.VISIBLE else View.GONE
            holder.binding.checkTarget.setOnCheckedChangeListener(null)
            holder.binding.checkTarget.isChecked = item.isKeptAlive

            if (item.isAutoVpnProtected) {
                // Always-on protection: let the user see it, but not turn it off,
                // since that is exactly the "VPN mati" problem being solved here.
                holder.binding.checkTarget.isEnabled = false
            } else {
                holder.binding.checkTarget.isEnabled = true
                holder.binding.checkTarget.setOnCheckedChangeListener { _, isChecked ->
                    item.isKeptAlive = isChecked
                    persistSelection()
                }
            }

            holder.itemView.setOnClickListener {
                if (!item.isAutoVpnProtected) {
                    holder.binding.checkTarget.toggle()
                }
            }
        }

        override fun getItemCount(): Int = filteredList.size
    }

    private fun persistSelection() {
        // Only manually-toggled apps are persisted; auto-detected VPN apps are
        // re-detected fresh every boost run so a newly installed VPN is covered too.
        val manuallyKept = appList.filter { it.isKeptAlive && !it.isAutoVpnProtected }
            .map { it.packageName }
            .toSet()
        preferenceManager.keepAliveApps = manuallyKept
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, KeepAliveAppsActivity::class.java))
        }
    }
}
