package com.metcode

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.BitmapFactory
import android.view.View
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.SpinnerAdapter
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.TextView

/** One dropdown entry. toString() is what the closed spinner shows and what the code reads (the code or label). */
class Choice(val code: String, val desc: String, val label: String = code) {
    override fun toString() = label
}

/** Closed spinner shows only the code; the open list shows "code - description" in the app language. */
class ChoiceAdapter(
    context: Context,
    items: List<Choice>,
    private val iconDir: String? = null,
    private val centerSelected: Boolean = true
) : ArrayAdapter<Choice>(context, R.layout.spinner_item, items) {

    init { setDropDownViewResource(R.layout.spinner_dropdown_item) }

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = super.getDropDownView(position, convertView, parent) as TextView
        val c = getItem(position)!!
        v.text = if (c.desc.isEmpty()) c.label else "${c.code} \u2014 ${c.desc}"
        v.isSingleLine = false
        v.maxLines = 8
        v.ellipsize = null
        if (iconDir != null) {
            // small picture before the text: assets/icons/<iconDir>/<code>.png
            v.setCompoundDrawablesRelative(Icons.get(context, iconDir, c.code), null, null, null)
            v.compoundDrawablePadding = (10 * context.resources.displayMetrics.density).toInt()
        }
        return Style.styleInput(context, v)
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = Style.styleInput(context, super.getView(position, convertView, parent) as TextView)
        if (centerSelected) {
            v.gravity = Gravity.CENTER
            v.textAlignment = View.TEXT_ALIGNMENT_CENTER
        }
        return v
    }
}

/** Small pictures for the lists of a3, ww, W1 and W2: assets/icons/a3/0.png, assets/icons/ww/00.png, assets/icons/past/0.png ("/" is slash.png). */
object Icons {
    /** assets/icons/<dir>/<code>.png (or .jpg); the code "/" is the file "slash". Returns null when there is no file. */
    fun get(c: Context, dir: String, code: String): Drawable? {
        val name = if (code == "/") "slash" else code
        for (ext in arrayOf("png", "jpg", "jpeg")) {
            try {
                val bmp = c.assets.open("icons/$dir/$name.$ext").use { BitmapFactory.decodeStream(it) } ?: continue
                val size = (28 * c.resources.displayMetrics.density).toInt()
                return BitmapDrawable(c.resources, bmp).apply { setBounds(0, 0, size, size) }
            } catch (_: Exception) {}
        }
        return null
    }
}

/** Wind direction list: 000, 010 ... 360, 099 (variable) and "/"; the box also accepts typing. */
class DirectionAdapter(context: Context) : ArrayAdapter<String>(context, R.layout.spinner_item, items()) {
    init { setDropDownViewResource(R.layout.spinner_dropdown_item) }
    companion object {
        fun items(): List<String> = (0..36).map { "%03d".format(it * 10) } + listOf("099", "/")
    }
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = Style.styleInput(context, super.getView(position, convertView, parent) as TextView)
        v.gravity = Gravity.CENTER
        v.textAlignment = View.TEXT_ALIGNMENT_CENTER
        return v
    }

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = Style.styleInput(context, super.getDropDownView(position, convertView, parent) as TextView)
        v.isSingleLine = true
        return v
    }
    override fun getFilter(): Filter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?) = FilterResults().apply { val all = items(); values = all; count = all.size }
        override fun publishResults(constraint: CharSequence?, results: FilterResults?) { notifyDataSetChanged() }
        override fun convertResultToString(resultValue: Any?) = resultValue.toString()
    }
}

/** Plain text list (N, unit, cloud type...) with the app text size and font. */
class StyledArrayAdapter(
    context: Context,
    items: List<String>,
    layout: Int = R.layout.spinner_item,
    private val iconDir: String? = null,
    private val followAppDirection: Boolean = false,
    private val centerSelected: Boolean = true
) : ArrayAdapter<String>(context, layout, items) {
    init { setDropDownViewResource(R.layout.spinner_dropdown_item) }

    private fun styleItem(view: TextView, center: Boolean = false): TextView {
        Style.styleInput(context, view)
        if (followAppDirection) {
            val rtl = Lang.isFa(context)
            view.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            view.textDirection = if (rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            view.gravity = if (center) Gravity.CENTER else Gravity.CENTER_VERTICAL or (if (rtl) Gravity.RIGHT else Gravity.LEFT)
            view.textAlignment = if (center) View.TEXT_ALIGNMENT_CENTER else View.TEXT_ALIGNMENT_GRAVITY
        } else if (center) {
            view.gravity = Gravity.CENTER
            view.textAlignment = View.TEXT_ALIGNMENT_CENTER
        }
        return view
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        styleItem(super.getView(position, convertView, parent) as TextView, centerSelected)

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = super.getDropDownView(position, convertView, parent) as TextView
        if (iconDir != null) {
            v.setCompoundDrawablesRelative(Icons.get(context, iconDir, getItem(position) ?: ""), null, null, null)
            v.compoundDrawablePadding = (10 * context.resources.displayMetrics.density).toInt()
        }
        return styleItem(v)
    }
}

/** List for the snow boxes: always shows every item, and picking one puts only its code into the box. */
class SpecialAdapter(context: Context, private val all: List<Choice>) :
    ArrayAdapter<Choice>(context, R.layout.spinner_item, all) {

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = super.getView(position, convertView, parent) as TextView
        val c = getItem(position)!!
        v.text = "${c.code} \u2014 ${c.desc}"
        v.isSingleLine = false
        v.maxLines = 4
        v.ellipsize = null
        Style.styleInput(context, v)
        v.gravity = Gravity.CENTER
        v.textAlignment = View.TEXT_ALIGNMENT_CENTER
        return v
    }

    override fun getFilter(): Filter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?) = FilterResults().apply { values = all; count = all.size }
        override fun publishResults(constraint: CharSequence?, results: FilterResults?) { notifyDataSetChanged() }
        override fun convertResultToString(resultValue: Any?) = (resultValue as Choice).code
    }
}

/** The dropdown lists, read from lang_en.txt / lang_fa.txt (sections [a3], [e], [eprime], [h], [past], [ww], [iw], [ir], [ix], [total], [fresh]). */
object Choices {
    var a3: List<Choice> = emptyList()
    var e: List<Choice> = emptyList()
    var ePrime: List<Choice> = emptyList()
    var h: List<Choice> = emptyList()
    var past: List<Choice> = emptyList()
    var ww: List<Choice> = emptyList()
    var iw: List<Choice> = emptyList()
    var ir: List<Choice> = emptyList()
    var ix: List<Choice> = emptyList()
    var totalSnowSpecial: List<Choice> = emptyList()
    var freshSnowSpecial: List<Choice> = emptyList()
    /** Snow Depth and Fresh Snow dropdowns: "—" (nothing coded), then the special codes of the language files ([total] and [fresh]). */
    var totalSnow: List<Choice> = emptyList()
    var freshSnow: List<Choice> = emptyList()

    fun load(c: Context) {
        fun t(name: String) = Lang.table(c, name).map { Choice(it.first, it.second) }
        a3 = t("a3"); e = t("e"); ePrime = t("eprime"); h = t("h"); past = t("past")
        ww = t("ww"); iw = t("iw"); ir = t("ir"); ix = t("ix")
        totalSnowSpecial = t("total")
        freshSnowSpecial = t("fresh")
        val none = Choice("", "", "\u2014")
        val persian = Lang.isFa(c)

        // WMO code table 3889: 001-996 are total snow depth in whole centimetres.
        val measuredSnowDepth = (1..996).map { cm ->
            val code = cm.toString().padStart(3, '0')
            val description = if (persian) "${cm} سانتی‌متر" else "${cm} cm"
            Choice(code, description)
        }
        totalSnow = listOf(none) + measuredSnowDepth + totalSnowSpecial

        // WMO code table 3870: the code values are converted to the 931ss group.
        // 00 = 0 mm; 91-96 = 1-6 mm; 01-55 = 10-550 mm; 56-90 = 600-4000 mm.
        val zeroFreshSnow = Choice(
            "0",
            if (persian) "۰ سانتی‌متر (۰ میلی‌متر)" else "0 cm (0 mm)"
        )
        val freshSnowMillimetres = (1..6).map { mm ->
            val amountCm = "0.${mm}"
            val description = if (persian) {
                "${amountCm} سانتی‌متر (${mm} میلی‌متر)"
            } else {
                "${amountCm} cm (${mm} mm)"
            }
            Choice(amountCm, description)
        }
        val freshSnowCentimetres = (1..55).map { cm ->
            val description = if (persian) {
                "${cm} سانتی‌متر (${cm * 10} میلی‌متر)"
            } else {
                "${cm} cm (${cm * 10} mm)"
            }
            Choice(cm.toString(), description)
        }
        val freshSnowLargeAmounts = (60..400 step 10).map { cm ->
            val description = if (persian) {
                "${cm} سانتی‌متر (${cm * 10} میلی‌متر)"
            } else {
                "${cm} cm (${cm * 10} mm)"
            }
            Choice(cm.toString(), description)
        }
        val lessThanOneMillimetre = freshSnowSpecial.filter { it.code == "1097" }
        val otherFreshSnowSpecial = freshSnowSpecial.filter { it.code != "1097" }
        freshSnow = listOf(none, zeroFreshSnow) +
            lessThanOneMillimetre +
            freshSnowMillimetres +
            freshSnowCentimetres +
            freshSnowLargeAmounts +
            otherFreshSnowSpecial
    }
}

/** Cloud base height list from WMO code table 1677 (hshs): "code - metres". Picking an item puts the metres into the box. */
class HeightAdapter(context: Context) : ArrayAdapter<Pair<Int, Int>>(context, R.layout.spinner_item, items()) {
    init { setDropDownViewResource(R.layout.spinner_dropdown_item) }

    companion object {
        /** hshs code -> base height in metres (00 = below 30 m, 01-50 = 30 m steps, 56-80 = 300 m steps, 81-89 = 1500 m steps). */
        fun items(): List<Pair<Int, Int>> {
            val l = mutableListOf(0 to 0)
            for (c in 1..50) l.add(c to c * 30)
            for (c in 56..80) l.add(c to (c - 50) * 300)
            for (c in 81..89) l.add(c to 9000 + (c - 80) * 1500)
            return l
        }
    }

    private fun labelAt(position: Int): String {
        val (code, metres) = getItem(position)!!
        return if (code == 0) "00 \\u2014 < 30 m" else "%02d \\u2014 %d m".format(code, metres)
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = Style.styleInput(context, super.getView(position, convertView, parent) as TextView)
        v.text = labelAt(position)
        v.isSingleLine = true
        v.gravity = Gravity.CENTER
        v.textAlignment = View.TEXT_ALIGNMENT_CENTER
        return v
    }

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = Style.styleInput(context, super.getDropDownView(position, convertView, parent) as TextView)
        v.text = labelAt(position)
        v.isSingleLine = true
        return v
    }

    override fun getFilter(): Filter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?) = FilterResults().apply { val all = items(); values = all; count = all.size }
        override fun publishResults(constraint: CharSequence?, results: FilterResults?) { notifyDataSetChanged() }
        @Suppress("UNCHECKED_CAST")
        override fun convertResultToString(resultValue: Any?) = (resultValue as Pair<Int, Int>).second.toString()
    }
}
