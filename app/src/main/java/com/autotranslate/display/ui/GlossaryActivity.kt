package com.autotranslate.display.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.autotranslate.display.data.GlossaryManager
import com.autotranslate.display.data.PrefsManager
import com.autotranslate.display.databinding.ActivityGlossaryBinding
import com.autotranslate.display.databinding.ItemGlossaryRowBinding
import com.autotranslate.display.engine.TranslationRepository

class GlossaryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGlossaryBinding
    private lateinit var prefs: PrefsManager
    private lateinit var repo: TranslationRepository
    private val adapter = GlossaryAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGlossaryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        repo = TranslationRepository.getInstance(this)

        binding.rvGlossary.layoutManager = LinearLayoutManager(this)
        binding.rvGlossary.adapter = adapter

        binding.btnClearCache.setOnClickListener {
            repo.clearCaches()
            refreshData()
            Toast.makeText(this, "Cache cleared", Toast.LENGTH_SHORT).show()
        }

        binding.btnAddTerm.setOnClickListener {
            val cn = binding.etTermCn.text?.toString().orEmpty().trim()
            val en = binding.etTermEn.text?.toString().orEmpty().trim()
            if (cn.isEmpty() || en.isEmpty()) {
                Toast.makeText(this, "Enter both Chinese and English terms", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val map = prefs.getCustomGlossary().toMutableMap()
            map[cn] = en
            prefs.setCustomGlossary(map)
            binding.etTermCn.setText("")
            binding.etTermEn.setText("")
            refreshData()
        }

        refreshData()
    }

    private fun refreshData() {
        val custom = prefs.getCustomGlossary()
        val cachedCount = repo.cacheDb.getCount()
        binding.tvStats.text =
            "Built-in CoolApk Glossary: ${GlossaryManager.BUILT_IN_TERMS.size} terms • " +
                "Custom Overrides: ${custom.size} • Cached Translations: $cachedCount"
        adapter.submit(custom.entries.map { it.key to it.value })
    }

    inner class GlossaryAdapter : RecyclerView.Adapter<GlossaryAdapter.VH>() {
        private var items: List<Pair<String, String>> = emptyList()

        fun submit(newItems: List<Pair<String, String>>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val row = ItemGlossaryRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(row)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.bind(items[position])
        }

        inner class VH(private val b: ItemGlossaryRowBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(pair: Pair<String, String>) {
                b.tvPair.text = "${pair.first}  ->  ${pair.second}"
                b.btnDeleteTerm.setOnClickListener {
                    val map = prefs.getCustomGlossary().toMutableMap()
                    map.remove(pair.first)
                    prefs.setCustomGlossary(map)
                    refreshData()
                }
            }
        }
    }
}
