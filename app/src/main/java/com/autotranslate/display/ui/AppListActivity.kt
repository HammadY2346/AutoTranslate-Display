package com.autotranslate.display.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.autotranslate.display.data.PrefsManager
import com.autotranslate.display.databinding.ActivityAppListBinding
import com.autotranslate.display.databinding.ItemAppRowBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppListActivity : AppCompatActivity() {

    data class AppEntry(
        val label: String,
        val packageName: String,
        var selected: Boolean
    )

    private lateinit var binding: ActivityAppListBinding
    private lateinit var prefs: PrefsManager
    private var allApps: List<AppEntry> = emptyList()
    private val adapter = AppAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAppListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        binding.rvApps.layoutManager = LinearLayoutManager(this)
        binding.rvApps.adapter = adapter

        binding.etSearchApps.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterApps(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        loadInstalledApps()
    }

    private fun loadInstalledApps() {
        lifecycleScope.launch {
            val targetSet = prefs.targetPackages
            val list = withContext(Dispatchers.IO) {
                val pm = packageManager
                val installed = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                installed
                    .filter { it.packageName != packageName }
                    .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 || targetSet.contains(it.packageName) }
                    .map { info ->
                        val label = pm.getApplicationLabel(info).toString()
                        AppEntry(label, info.packageName, targetSet.contains(info.packageName))
                    }
                    .sortedWith(
                        compareByDescending<AppEntry> { it.selected }
                            .thenByDescending { PrefsManager.DEFAULT_CHINESE_PACKAGES.contains(it.packageName) }
                            .thenBy { it.label.lowercase() }
                    )
            }
            allApps = list
            adapter.submit(list)
        }
    }

    private fun filterApps(query: String) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            allApps
        } else {
            allApps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
        adapter.submit(filtered)
    }

    inner class AppAdapter : RecyclerView.Adapter<AppAdapter.VH>() {
        private var items: List<AppEntry> = emptyList()

        fun submit(newItems: List<AppEntry>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val row = ItemAppRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(row)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.bind(items[position])
        }

        inner class VH(private val b: ItemAppRowBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: AppEntry) {
                b.tvAppName.text = item.label
                b.tvPackageName.text = item.packageName
                b.switchTarget.setOnCheckedChangeListener(null)
                b.switchTarget.isChecked = item.selected
                b.switchTarget.setOnCheckedChangeListener { _, checked ->
                    item.selected = checked
                    val updated = prefs.targetPackages.toMutableSet()
                    if (checked) updated.add(item.packageName) else updated.remove(item.packageName)
                    prefs.targetPackages = updated
                }
            }
        }
    }
}
