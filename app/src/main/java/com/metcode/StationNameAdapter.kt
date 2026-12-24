package com.metcode

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import android.widget.TextView
import java.text.Normalizer
import java.util.Locale

/**
 * Searchable station selector. Matches typed text anywhere in the station name
 * and normalizes common Arabic/Persian character variants.
 */
class StationNameAdapter(
    context: Context,
    stationNames: List<String>,
    private val rowLayoutRes: Int = R.layout.spinner_dropdown_item
) : BaseAdapter(), Filterable {

    private val inflater = LayoutInflater.from(context)
    private val allNames = stationNames.toList()

    @Volatile
    private var visibleEntries: List<IndexedValue<String>> =
        allNames.mapIndexed { index, name -> IndexedValue(index, name) }

    override fun getCount(): Int = visibleEntries.size

    override fun getItem(position: Int): String? = visibleEntries.getOrNull(position)?.value

    /** Returns the record index in the original StationData order after filtering. */
    fun sourceIndexAt(position: Int): Int? = visibleEntries.getOrNull(position)?.index

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        createRow(position, convertView, parent)

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
        createRow(position, convertView, parent)

    private fun createRow(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = (convertView as? TextView)
            ?: inflater.inflate(rowLayoutRes, parent, false) as TextView
        if (rowLayoutRes == R.layout.language_station_dropdown_item) {
            row.layoutDirection = parent.layoutDirection
            row.textDirection = parent.textDirection
            row.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        row.text = getItem(position).orEmpty()
        return row
    }

    override fun getFilter(): Filter = stationFilter

    private val stationFilter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?): FilterResults {
            val matches = matchingIndices(constraint?.toString().orEmpty(), allNames)
                .map { index -> IndexedValue(index, allNames[index]) }
            return FilterResults().apply {
                values = matches
                count = matches.size
            }
        }

        override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
            @Suppress("UNCHECKED_CAST")
            visibleEntries = results?.values as? List<IndexedValue<String>> ?: emptyList()
            notifyDataSetChanged()
        }

        override fun convertResultToString(resultValue: Any?): CharSequence =
            resultValue as? String ?: ""
    }

    companion object {
        /** Stable source indices keep duplicate display names bound to their own station records. */
        fun matchingIndices(query: String, stationNames: List<String>): List<Int> {
            val normalizedQuery = normalize(query)
            return stationNames.indices.filter { index ->
                normalizedQuery.isEmpty() || normalize(stationNames[index]).contains(normalizedQuery)
            }
        }

        private fun normalize(value: String): String {
            return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
                .replace('ي', 'ی')
                .replace('ك', 'ک')
                .replace('ـ', ' ')
                .replace("\u200C", "")
                .trim()
                .replace(Regex("\\s+"), " ")
                .lowercase(Locale.ROOT)
        }
    }
}
