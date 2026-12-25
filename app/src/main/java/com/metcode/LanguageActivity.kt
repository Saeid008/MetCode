package com.metcode

import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * First launch only: the phone language sets the initial display language, but the user must explicitly select a
 * language card and a station before Continue saves the choices and opens the opening screen.
 */
class LanguageActivity : BaseActivity() {

    private var selected = "en"
    private var hasSelectedLanguage = false
    private var renderer: () -> Unit = {}
    private var selectedStationName: String? = null
    private lateinit var continueButton: TextView
    private lateinit var stationRow: LinearLayout
    private lateinit var stationField: BidirectionalDeleteAutoCompleteTextView
    private lateinit var stationHintView: TextView
    private lateinit var gpsButton: ImageView
    private var stationDropdownRequestPending = false
    private var lastDropdownRequestAt = 0L
    private lateinit var stationAdapter: StationNameAdapter
    private lateinit var stationLocator: StationLocationPicker
    private lateinit var stationCatalogUpdater: StationCatalogUpdater
    private lateinit var stationCatalogUpdateButton: LinearLayout
    private lateinit var stationCatalogUpdateIcon: ImageView
    private lateinit var stationCatalogUpdateLabel: TextView
    private lateinit var stationCatalogUpdateStatus: TextView
    private var stationCatalogUpdateRunning = false
    private var selectedStationWmo: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Lang.isChosen(this)) { openNext(); return }
        selected = if (phoneLanguage() == "fa") "fa" else "en"
        stationCatalogUpdater = StationCatalogUpdater(this)

        val d = resources.displayMetrics.density
        fun dp(x: Int) = (x * d).toInt()
        val version = AppVersion.get(this)
        val blue = Color.parseColor("#1565C0")
        fun glassBackground(isSelected: Boolean, radiusDp: Int = 18) = GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(if (isSelected) "#40FFFFFF" else "#1FFFFFFF"))
            setStroke(dp(2), if (isSelected) Color.WHITE else Color.parseColor("#33FFFFFF"))
        }

        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val root = FrameLayout(this)
        val bg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        bg.setImageDrawable(SplashPhoto.background(this))
        root.addView(bg, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // darker at the top and bottom so the text stays readable over any photo
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xB3000000.toInt(), 0x66000000, 0xB3000000.toInt()))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(40), dp(24), dp(32)) }

        val title = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f); setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
        }
        col.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        val rule = View(this).apply { background = GradientDrawable().apply { cornerRadius = dp(2).toFloat(); setColor(Color.parseColor("#FFC107")) } }
        col.addView(rule, LinearLayout.LayoutParams(dp(48), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(36) })

        // one language card: ring or filled check on the start side, the language name next to it
        val cards = HashMap<String, Triple<LinearLayout, TextView, TextView>>()
        fun option(label: String, code: String) {
            val tick = TextView(this).apply { text = "\u2713"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD) }
            val name = TextView(this).apply { text = label; setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f); setTextColor(Color.WHITE) }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(18), dp(20), dp(18))
                isClickable = true
                isFocusable = true
                contentDescription = if (code == "fa") "فارسی" else "English"
                setOnClickListener {
                    selected = code
                    hasSelectedLanguage = true
                    renderer()
                }
            }
            row.addView(tick, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(16) })
            row.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            cards[code] = Triple(row, tick, name)
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14) })
        }
        option("English", "en")
        option("\u0641\u0627\u0631\u0633\u06CC", "fa")

        stationRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(8), dp(6), dp(8))
            background = glassBackground(isSelected = false)
        }
        stationHintView = TextView(this).apply {
            setTypeface(typeface, Typeface.NORMAL)
            setTextColor(Color.parseColor("#F2FFFFFF"))
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setSingleLine(true)
            maxLines = 1
            includeFontPadding = false
            setPadding(dp(2), 0, dp(2), 0)
            isClickable = false
            isFocusable = false
        }
        stationHintView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            sizeStationHintToFit()
        }
        stationField = BidirectionalDeleteAutoCompleteTextView(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(2), 0, dp(2), 0)
            background = null
            minHeight = dp(48)
            isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTypeface(typeface, Typeface.NORMAL)
            setTextColor(Color.WHITE)
            threshold = 0
            dropDownHeight = dp(320)
            setDropDownBackgroundDrawable(
                ContextCompat.getDrawable(this@LanguageActivity, R.drawable.bg_language_station_popup)
            )
            contentDescription = stationText("hint_station")
        }
        val stationInput = FrameLayout(this).apply {
            addView(stationHintView, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))
            addView(stationField, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL
            ))
        }
        stationRow.addView(stationInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        gpsButton = ImageView(this).apply {
            setImageResource(R.drawable.ic_pin)
            imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this@LanguageActivity, R.color.primary))
            val mask = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.WHITE)
            }
            background = RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#55FFFFFF")),
                glassBackground(isSelected = false, radiusDp = 14),
                mask
            )
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = stationText("gps_button_description")
            isClickable = true
            isFocusable = true
        }
        stationRow.addView(gpsButton, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
            marginStart = dp(6)
        })
        col.addView(stationRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        stationAdapter = StationNameAdapter(
            this,
            stationDisplayNames(),
            R.layout.language_station_dropdown_item
        )
        stationField.setAdapter(stationAdapter)
        stationField.setDropDownWidth(minOf(
            dp(320),
            resources.displayMetrics.widthPixels - dp(48)
        ))
        stationField.setOnClickListener { openStationDropdown() }
        stationField.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) openStationDropdown()
        }
        stationField.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                val current = s?.toString().orEmpty()
                if (selectedStationName != null && current != selectedStationDisplayName()) {
                    selectedStationName = null
                    selectedStationWmo = null
                }
                stationHintView.visibility = if (current.isEmpty()) View.VISIBLE else View.INVISIBLE
                updateContinueState()
            }
        })
        stationField.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            val stationIndex = stationAdapter.sourceIndexAt(position) ?: return@OnItemClickListener
            setSelectedStation(StationData.names[stationIndex])
        }
        stationLocator = StationLocationPicker(this, { selected }) { name ->
            setSelectedStation(name)
        }
        gpsButton.setOnClickListener { stationLocator.request() }

        // A compact refresh action sits beneath the station selector on the first-run page.
        stationCatalogUpdateButton = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = RippleDrawable(
                ColorStateList.valueOf(Color.parseColor("#55FFFFFF")),
                GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#18FFFFFF"))
                    setStroke(dp(1), Color.parseColor("#55FFFFFF"))
                },
                null
            )
            isClickable = true
            isFocusable = true
            contentDescription = if (selected == "fa") "به‌روزرسانی فهرست ایستگاه‌ها" else "Update station list"
            setOnClickListener { startStationCatalogUpdate() }
        }
        stationCatalogUpdateIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_refresh)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        stationCatalogUpdateLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        stationCatalogUpdateButton.addView(
            stationCatalogUpdateIcon,
            LinearLayout.LayoutParams(dp(26), dp(26))
        )
        stationCatalogUpdateButton.addView(
            stationCatalogUpdateLabel,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(3)
            }
        )
        col.addView(
            stationCatalogUpdateButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(10)
            }
        )
        stationCatalogUpdateStatus = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#E6FFFFFF"))
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        col.addView(
            stationCatalogUpdateStatus,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
                bottomMargin = dp(5)
            }
        )

        col.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))

        // Continue remains disabled until both selections are explicitly completed.
        continueButton = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f); setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#B35D6873"), Color.parseColor("#B36E7883"))
            ).apply { cornerRadius = dp(30).toFloat() }
            elevation = 0f
            isEnabled = false
            isClickable = false
            isFocusable = false
            setOnClickListener {
                if (!canContinue()) {
                    updateContinueState()
                    return@setOnClickListener
                }
                Lang.set(this@LanguageActivity, selected)
                saveSelectedStation()
                openNext()
            }
        }
        col.addView(continueButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)))
        val ver = TextView(this).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); setTextColor(Color.parseColor("#CCFFFFFF")); gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) }
        col.addView(ver)
        val contentScroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
        }
        contentScroll.addView(
            col,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(contentScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)

        // everything that depends on the selection
        renderer = {
            val fa = selected == "fa"
            title.text = if (fa) "زبان و ایستگاه خود را انتخاب کنید" else "Choose your language and station"
            continueButton.text = if (fa) "\u0627\u062F\u0627\u0645\u0647" else "Continue"
            stationCatalogUpdateLabel.text = Lang.t(this, "station_list_update", selected)
            stationCatalogUpdateButton.contentDescription = stationCatalogUpdateLabel.text
            if (!stationCatalogUpdateRunning) {
                stationCatalogUpdateStatus.text = stationCatalogLastUpdatedLabel()
            } else {
                stationCatalogUpdateStatus.text = Lang.t(this, "station_list_checking", selected)
            }
            ver.text = String.format(java.util.Locale.US, if (fa) "نسخه %s" else "Version %s", version)
            root.layoutDirection = if (fa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            stationRow.layoutDirection = if (fa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            stationField.textDirection = if (fa) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            stationField.hint = ""
            stationField.contentDescription = stationText("hint_station")
            stationField.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            stationHintView.layoutDirection = if (fa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            stationHintView.textDirection = if (fa) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            stationHintView.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            stationHintView.text = stationHintLines()
            sizeStationHintToFit()
            stationHintView.visibility = if (stationField.text.isNullOrEmpty()) View.VISIBLE else View.INVISIBLE
            stationAdapter = StationNameAdapter(
                this,
                stationDisplayNames(),
                R.layout.language_station_dropdown_item
            )
            stationField.setAdapter(stationAdapter)
            if (selectedStationName != null) {
                stationField.setText(selectedStationDisplayName(), false)
            } else {
                stationField.text.clear()
            }
            gpsButton.contentDescription = stationText("gps_button_description")
            for ((code, c) in cards) {
                val on = hasSelectedLanguage && code == selected
                c.first.background = glassBackground(on)
                c.second.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (on) setColor(Color.WHITE) else { setColor(Color.TRANSPARENT); setStroke(dp(2), Color.parseColor("#99FFFFFF")) }
                }
                c.second.setTextColor(if (on) blue else Color.TRANSPARENT)
            }
            updateContinueState()
        }
        renderer()
        stationCatalogUpdateStatus.text = stationCatalogLastUpdatedLabel()
        // On a fresh install the built-in list is immediately usable while GitHub is queried in the background.
        startStationCatalogUpdate()
    }

    private fun stationCatalogText(key: String): String =
        Lang.t(this, key, selected)

    private fun stationCatalogLastUpdatedLabel(timestampMillis: Long = stationCatalogUpdater.lastUpdatedAt()): String {
        if (timestampMillis <= 0L) return stationCatalogText("station_list_builtin")
        val formatted = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            .format(Date(timestampMillis))
        return String.format(Locale.US, stationCatalogText("station_list_last_updated"), formatted)
    }

    private fun startStationCatalogUpdate() {
        if (stationCatalogUpdateRunning) return
        stationCatalogUpdateRunning = true
        val previousSelectedName = selectedStationName
        val previousSelectedWmo = selectedStationWmo
            ?: previousSelectedName?.let { StationData.recordForName(it)?.wmo }
        val queryBeforeUpdate = stationField.text?.toString().orEmpty()

        stationCatalogUpdateButton.isEnabled = false
        stationCatalogUpdateButton.alpha = 0.62f
        stationCatalogUpdateLabel.text = stationCatalogText("station_list_updating")
        stationCatalogUpdateStatus.text = stationCatalogText("station_list_checking")
        stationField.isEnabled = false
        gpsButton.isEnabled = false

        stationCatalogUpdater.update { result ->
            stationCatalogUpdateRunning = false
            if (isFinishing || isDestroyed) return@update

            stationCatalogUpdateButton.isEnabled = true
            stationCatalogUpdateButton.alpha = 1f
            stationCatalogUpdateLabel.text = stationCatalogText("station_list_update")
            stationField.isEnabled = true
            gpsButton.isEnabled = true

            refreshStationPickerAfterCatalogUpdate(
                previousSelectedName,
                previousSelectedWmo,
                queryBeforeUpdate
            )

            stationCatalogUpdateStatus.text = when (result.status) {
                StationCatalogUpdateStatus.UPDATED ->
                    String.format(Locale.US, stationCatalogText("station_list_update_success"), result.stationCount) +
                        "\n" + stationCatalogLastUpdatedLabel(result.timestampMillis)
                StationCatalogUpdateStatus.UNCHANGED ->
                    String.format(Locale.US, stationCatalogText("station_list_update_unchanged"), result.stationCount) +
                        "\n" + stationCatalogLastUpdatedLabel(result.timestampMillis)
                StationCatalogUpdateStatus.FAILED ->
                    stationCatalogText("station_list_update_failed") + "\n" + stationCatalogLastUpdatedLabel()
            }
        }
    }

    private fun refreshStationPickerAfterCatalogUpdate(
        previousSelectedName: String?,
        previousSelectedWmo: String?,
        queryBeforeUpdate: String
    ) {
        val currentQuery = stationField.text?.toString().orEmpty()
        val queryChangedDuringUpdate = currentQuery != queryBeforeUpdate
        val currentRecord = selectedStationName?.let { StationData.recordForName(it) }
        val recordToKeep = currentRecord ?: previousSelectedWmo
            ?.let { StationData.recordForWmo(it) }
            ?.takeIf { !queryChangedDuringUpdate && selectedStationName == previousSelectedName }

        stationAdapter = StationNameAdapter(this, stationDisplayNames(), R.layout.language_station_dropdown_item)
        stationField.setAdapter(stationAdapter)

        val textToRestore = if (recordToKeep != null) {
            selectedStationName = recordToKeep.name
            selectedStationWmo = recordToKeep.wmo
            selectedStationDisplayName()
        } else {
            if (selectedStationName != null || (!queryChangedDuringUpdate && previousSelectedName != null)) {
                selectedStationName = null
                selectedStationWmo = null
                ""
            } else {
                selectedStationName = null
                selectedStationWmo = null
                currentQuery
            }
        }
        stationField.setText(textToRestore, false)
        stationHintView.visibility = if (textToRestore.isEmpty()) View.VISIBLE else View.INVISIBLE
        updateContinueState()
    }

    private fun openStationDropdown() {
        val now = android.os.SystemClock.uptimeMillis()
        if (stationDropdownRequestPending || now - lastDropdownRequestAt < 160L) return
        lastDropdownRequestAt = now
        stationDropdownRequestPending = true
        stationAdapter.filter.filter("") {
            stationField.post {
                stationDropdownRequestPending = false
                if (!isFinishing && stationField.hasFocus()) stationField.showDropDown()
            }
        }
    }

    private fun setSelectedStation(name: String) {
        if (name !in StationData.names) return
        selectedStationName = name
        selectedStationWmo = StationData.recordForName(name)?.wmo
        stationField.setText(selectedStationDisplayName(), false)
        stationHintView.visibility = View.INVISIBLE
        updateContinueState()
    }

    private fun canContinue(): Boolean =
        hasSelectedLanguage && selectedStationName?.let { it in StationData.names } == true

    private fun updateContinueState() {
        if (!::continueButton.isInitialized) return
        val enabled = canContinue()
        continueButton.isEnabled = enabled
        continueButton.isClickable = enabled
        continueButton.isFocusable = enabled
        continueButton.background = if (enabled) {
            val density = resources.displayMetrics.density
            val pill = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#1565C0"), Color.parseColor("#42A5F5"))
            ).apply { cornerRadius = 30f * density }
            RippleDrawable(ColorStateList.valueOf(Color.parseColor("#55FFFFFF")), pill, null)
        } else {
            val density = resources.displayMetrics.density
            GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#B35D6873"), Color.parseColor("#B36E7883"))
            ).apply { cornerRadius = 30f * density }
        }
        continueButton.elevation = if (enabled) 6f * resources.displayMetrics.density else 0f
        continueButton.alpha = if (enabled) 1f else 0.88f
    }

    private fun sizeStationHintToFit() {
        if (!::stationHintView.isInitialized || stationHintView.width <= 0) return
        val text = stationHintView.text ?: return
        val availableWidth = stationHintView.width - stationHintView.paddingLeft - stationHintView.paddingRight
        if (availableWidth <= 0) return

        val paint = android.text.TextPaint(stationHintView.paint)
        val selectedQuarterSp = (56 downTo 32).firstOrNull { quarterSp ->
            val sizePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                quarterSp / 4f,
                resources.displayMetrics
            )
            paint.textSize = sizePx
            paint.measureText(text, 0, text.length) <= availableWidth
        } ?: 32
        val selectedSizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            selectedQuarterSp / 4f,
            resources.displayMetrics
        )
        if (kotlin.math.abs(stationHintView.textSize - selectedSizePx) > 0.1f) {
            stationHintView.setTextSize(TypedValue.COMPLEX_UNIT_PX, selectedSizePx)
        }
    }

    private fun stationHintLines(): String =
        if (selected == "fa") "نام ایستگاه را تایپ کنید یا نماد GPS را انتخاب نمایید"
        else "Type station name or select GPS icon"

    private fun stationDisplayNames(): List<String> = StationData.names.indices.map { index ->
        stationDisplayName(index, selected)
    }

    private fun selectedStationDisplayName(): String {
        val index = StationData.names.indexOf(selectedStationName)
        return if (index >= 0) stationDisplayName(index, selected) else selectedStationName.orEmpty()
    }

    private fun stationDisplayName(index: Int, language: String): String =
        if (language == "fa") stationNameOnly(StationData.names[index])
        else StationEnglishNames.byWmo[StationData.wmo[index]].orEmpty()

    private fun saveSelectedStation() {
        val name = selectedStationName ?: return
        val index = StationData.names.indexOf(name)
        if (index < 0) return
        getSharedPreferences("metcode_station", MODE_PRIVATE).edit()
            .putString("name", name)
            .putString("height", StationData.heightsM[index].toString())
            .putString("lat", StationData.latN[index].toString())
            .putString("lon", StationData.lonE[index].toString())
            .putString("wmo", StationData.wmo[index])
            .putString("icao", StationData.icao[index])
            .commit()
    }

    private fun stationNameOnly(name: String): String {
        val index = StationData.names.indexOf(name)
        val wmo = StationData.wmo.getOrNull(index)?.takeIf { it.isNotBlank() } ?: return name
        val suffix = " - $wmo"
        return if (name.endsWith(suffix)) name.dropLast(suffix.length) else name
    }

    private fun stationText(key: String): String = when (key) {
        "hint_station" -> if (selected == "fa") {
            "نام ایستگاه را تایپ کنید یا نماد GPS را انتخاب نمایید"
        } else {
            "Type station name or select GPS icon"
        }
        "gps_button_description" -> if (selected == "fa") "یافتن نزدیک‌ترین ایستگاه با GPS" else "Find nearest station using GPS"
        else -> key
    }

    /** The phone's own language (not the app language, which is not chosen yet). */
    private fun phoneLanguage(): String {
        val cfg = Resources.getSystem().configuration
        return if (Build.VERSION.SDK_INT >= 24) cfg.locales[0].language else @Suppress("DEPRECATION") cfg.locale.language
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (::stationLocator.isInitialized) stationLocator.onRequestPermissionsResult(requestCode)
    }

    @Deprecated("Deprecated in Android, retained for the Google location settings resolution flow.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (::stationLocator.isInitialized) stationLocator.onActivityResult(requestCode, resultCode)
    }

    override fun onPause() {
        if (::stationLocator.isInitialized) stationLocator.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        if (::stationLocator.isInitialized) stationLocator.onDestroy()
        super.onDestroy()
    }

    private fun openNext() {
        startActivity(Intent(this, SplashActivity::class.java))
        finish()
    }
}
