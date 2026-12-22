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
    stationNames: List<String>
) : BaseAdapter(), Filterable {

    private val inflater = LayoutInflater.from(context)
    private val allNames = stationNames.toList()

    @Volatile
    private var visibleNames: List<String> = allNames

    override fun getCount(): Int = visibleNames.size

    override fun getItem(position: Int): String? = visibleNames.getOrNull(position)

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        createRow(position, convertView, parent)

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
        createRow(position, convertView, parent)

    private fun createRow(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = (convertView as? TextView)
            ?: inflater.inflate(R.layout.item_station_dropdown, parent, false) as TextView
        row.text = getItem(position).orEmpty()
        return row
    }

    override fun getFilter(): Filter = stationFilter

    private val stationFilter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?): FilterResults {
            val query = normalize(constraint?.toString().orEmpty())
            val matches = if (query.isEmpty()) {
                allNames
            } else {
                allNames.filter { normalize(it).contains(query) }
            }
            return FilterResults().apply {
                values = matches
                count = matches.size
            }
        }

        override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
            @Suppress("UNCHECKED_CAST")
            visibleNames = results?.values as? List<String> ?: emptyList()
            notifyDataSetChanged()
        }

        override fun convertResultToString(resultValue: Any?): CharSequence =
            resultValue as? String ?: ""
    }

    private fun normalize(value: String): String {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
            .replace('ي', 'ی')
            .replace('ك', 'ک')
            .replace('\u0640', ' ')
            .replace("\u200C", "")
            .trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ROOT)
    }
}
