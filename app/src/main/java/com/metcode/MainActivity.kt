@file:Suppress("SetTextI18n")

package com.metcode

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.provider.Settings
import androidx.core.app.ActivityCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.util.TypedValue
import kotlin.system.exitProcess
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.StyleSpan
import android.view.MotionEvent
import android.view.View
import android.graphics.Rect
import org.json.JSONObject
import androidx.core.content.ContextCompat
import android.widget.LinearLayout
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.text.util.Linkify
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.Spinner
import android.widget.Toast
import com.metcode.databinding.ActivityMainBinding
import java.io.File
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.text.iterator

class MainActivity : BaseActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var codeStore: StationCodeStore
    private lateinit var history: HistoryStore
    private lateinit var stationAdapter: StationNameAdapter
    private lateinit var stationCatalogUpdater: StationCatalogUpdater
    private var stationCatalogUpdateRunning = false
    private val autoFilled = HashMap<String, String>()
    private var editingReportId: Long? = null
    private var editingReportKind: String? = null
    private var editingReportYear: Int? = null
    private var editingReportMonth: Int? = null
    private var editingSnapshotVersion: Int = 1
    private var isRestoringReport = false
    private var preserveSavedCodes = false
    private var preservedMinMxCode = ""
    private var editingMinMaxIsMinimum: Boolean? = null
    private var editingMinMaxWindowStartMillis: Long? = null
    private var editingMinMaxWindowEndMillis: Long? = null
    private var minMaxPageWindowKey: String? = null
    private var lastAutoMinMaxDay: String? = null
    private var lastAutoMinMaxHour: String? = null
    private var lastAutoMinMaxRegionStation: String? = null
    private var lastAutoMinMaxRegionCode: String? = null

    private val homeDefaultSpinnerSelections = HashMap<Int, Int>()
    private val homeDefaultCheckStates = HashMap<Int, Boolean>()

    private var selectedHeight = 0.0
    private var selectedLatDeg = 0.0
    private var selectedLatMin = 0.0
    private var selectedStationName = ""

    /** True while the app itself writes into a field, so that write does not trigger a recalculation. */
    private var isUpdating = false

    private enum class Trigger { BAR, PCOR, QFE, T12, T, RH, WT }

    /** RH typed by the observer = RH is the source and WT is calculated; otherwise WT is the source. */
    private var primaryIsRH = false
    private var visInMeters = false
    /** True when the observer has entered ppp3 manually instead of deriving it from earlier QFE values. */
    private var manualTendency = false

    private var currentSynop = ""
    private var currentMetar = ""
    private var currentQcResult: QcResult? = null
    private var pendingUpdate: Updater.UpdateInfo? = null
    private var downloadedUpdateFile: File? = null
    private val handler = Handler(Looper.getMainLooper())
    // One-shot, foreground-only station lookup. Coordinates are kept only in memory.
    private val gpsPermissionRequestCode = 40827
    private val gpsSettingsRequestCode = 40828
    private var gpsSettingsResolutionPending = false
    private var stationLocationLookupRequested = false
    private var gpsLocationManager: LocationManager? = null
    private var gpsLocationListener: LocationListener? = null
    private var fusedLocationClient: FusedLocationProviderClient? = null
    private var fusedLocationCallback: LocationCallback? = null
    private var bestGpsLocation: Location? = null
    private val gpsTimeoutRunnable = Runnable { finishStationLocationLookup() }
    private val refreshRunnable = Runnable { refreshCodes() }
    private val minMaxClockRunnable = object : Runnable {
        override fun run() {
            if (binding.pageMinMx.visibility == View.VISIBLE) updateMinMxPage()
            handler.postDelayed(this, 30_000L)
        }
    }

    private val layerValueSpinners get() = listOf(binding.spCloud1Value, binding.spCloud2Value, binding.spCloud3Value, binding.spCloud4Value)
    private val layerTypeSpinners get() = listOf(binding.spCloud1Type, binding.spCloud2Type, binding.spCloud3Type, binding.spCloud4Type)
    private val layerHeightFields get() = listOf(binding.etCloud1Height, binding.etCloud2Height, binding.etCloud3Height, binding.etCloud4Height)

    override fun onCreate(savedInstanceState: Bundle?) {
        Locale.setDefault(Locale.US) // ASCII digits and "." in every number the app writes
        Appearance.apply(this)
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyUiText(binding.root)
        setupSoilMoistureLabels()
        compactStationSummaryCards()
        alignWindIndicatorLabel()

        // Match CL, CM and CH values to the Nh spinner's configured input font and size.
        listOf(binding.tvCL, binding.tvCM, binding.tvCH).forEach {
            Style.styleInput(this, it)
        }

        Choices.load(this)
        setupChoices()
        setupMenu()
        setupUi()
        codeStore = StationCodeStore(this)
        history = HistoryStore(this)

        setupStation()
        setupReactiveFields()
        setupTimeAndReportType()
        setupCloudAndN()
        setupVisibilityUnit()
        setupTendency()
        setupSimpleSpinners()
        binding.tvSynopOut.setOnClickListener { copyText("SYNOP", currentSynop) }
        binding.tvMetarOut.setOnClickListener { copyText("METAR", currentMetar) }
        binding.qcStatusRow.setOnClickListener { showQcDetails() }
        Style.font(this, binding.tvQcIndicator)
        Style.font(this, binding.tvQcSummary)
        val appPrefs = getSharedPreferences("metcode_prefs", MODE_PRIVATE)
        binding.cbIncludeQnhInch.isChecked = appPrefs.getBoolean("qnh_inch", false)
        binding.cbIncludeQnhInch.setOnCheckedChangeListener { _, on -> appPrefs.edit().putBoolean("qnh_inch", on).apply(); scheduleRefresh() }

        binding.spVisUnit.setSelection(0)   // visibility unit: km
        setSpinnerValue(binding.spIX, "2")   // IX default 2
        setSpinnerValue(binding.spIW, "1")   // IW default 1
        setSpinnerValue(binding.spE, "/")
        setSpinnerValue(binding.spEPrime, "/")
        setSpinnerValue(binding.spA3, "/")
        applyIxLock()
        applyHourSections(null)

        // every field change rebuilds the codes at once
        attachRefreshWatchers(binding.root)
        restoreStation()
        fillPhoneTime()
        captureHomeFormDefaults()
        refreshCodes()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(minMaxClockRunnable)
        if (binding.pageMinMx.visibility == View.VISIBLE) updateMinMxPage()
        handler.postDelayed(minMaxClockRunnable, 30_000L)
    }

    override fun onPause() {
        handler.removeCallbacks(minMaxClockRunnable)
        // The Google settings resolution dialog temporarily pauses this Activity.
        if (!gpsSettingsResolutionPending) {
            stationLocationLookupRequested = false
            stopLocationUpdates()
        }
        super.onPause()
    }

    @Deprecated("Deprecated in Android, retained for compatibility with the Google settings resolution flow.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != gpsSettingsRequestCode) return

        gpsSettingsResolutionPending = false
        if (resultCode == android.app.Activity.RESULT_OK) {
            if (stationLocationLookupRequested) {
                requestFusedLocationUpdates(createStationLocationRequest())
            }
        } else {
            // The user dismissed the Google prompt; try the device GPS provider instead.
            startGpsStationLookup()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != gpsPermissionRequestCode) return

        val fineGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted) {
            startStationLocationLookup()
        } else {
            Toast.makeText(this, T("gps_permission_denied"), Toast.LENGTH_LONG).show()
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun watcher(onChanged: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) { if (!isUpdating) onChanged() }
    }

    /** Accepts "-3.5", "−3,5", Persian or Arabic digits and stray spaces. */
    private fun parseNumber(raw: String): Double? {
        val sb = StringBuilder()
        for (c in raw.trim()) {
            when (c) {
                in '\u0660'..'\u0669' -> sb.append('0' + (c - '\u0660'))
                in '\u06F0'..'\u06F9' -> sb.append('0' + (c - '\u06F0'))
                '\u066B', '\u066C', '\u060C', ',' -> sb.append('.')
                '\u2212', '\u2013', '\u2014', '\u2011' -> sb.append('-')
                ' ' -> {}
                else -> sb.append(c)
            }
        }
        return sb.toString().toDoubleOrNull()
    }

    private fun EditText.num(): Double? = parseNumber(text.toString())
    private fun EditText.int(): Int? = num()?.roundToInt()
    private fun EditText.precip(): Double? { val t = text.toString().trim().uppercase(); return if (t == "TR") 0.01 else parseNumber(t) }
    private fun Double.f1() = if (isNaN() || isInfinite()) "" else "%.1f".format(this).let { if (it == "-0.0") "0.0" else it }
    private fun Double.f2() = if (isNaN() || isInfinite()) "" else "%.2f".format(this).let { if (it == "-0.00") "0.00" else it }
    private fun r1(x: Double) = Math.round(x * 10.0) / 10.0

    /** Writes into a field without triggering the calculation watchers (the code panel still refreshes). */
    private fun setField(field: EditText, value: String) {
        isUpdating = true
        try { field.setText(value) } finally { isUpdating = false }
    }

    private fun setSpinnerValue(spinner: Spinner, value: String) {
        val adapter = spinner.adapter ?: return
        for (i in 0 until adapter.count) if (adapter.getItem(i).toString() == value) { spinner.setSelection(i); return }
    }

    private fun spinnerText(spinner: Spinner) = spinner.selectedItem?.toString() ?: ""

    private fun boldText(text: String): CharSequence {
        val s = SpannableString(text)
        s.setSpan(StyleSpan(Typeface.BOLD), 0, s.length, 0)
        return s
    }

    /** Text from the language file; when the file has no such line, the built-in English or Persian default. */
    private fun Td(key: String, en: String, fa: String) = if (Lang.hasKey(this, key)) T(key) else if (Lang.isFa(this)) fa else en

    /** Closes the app and opens it again, so the new language and its direction apply everywhere. */
    private fun restartApp() {
        val i = Intent(this, SplashActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("restart", true)
        startActivity(i)
        finishAffinity()
        exitProcess(0)
    }

    /** Text from the language file (assets/lang_en.txt or lang_fa.txt). */
    private fun T(key: String) = Lang.t(this, key)

    /** Language-file text with a format, always with ASCII digits. */
    private fun fmt(key: String, vararg args: Any) = String.format(Locale.US, T(key), *args)

    /** Keeps each "5aPPP (label)" together so a group code and its label never split across two lines. */
    private fun keepTogether(t: String) =
        Regex("(\\S+) \\(([^)]*)\\)").replace(t) { r -> (r.groupValues[1] + " (" + r.groupValues[2] + ")").replace(' ', '\u00A0') }

    /** Fills every label, title and hint that carries a key in android:tag, and applies the sizes and font of assets/style.txt. */
    private fun applyUiText(v: View) {
        val tag = v.tag as? String
        if (tag != null && tag.isNotEmpty() && Lang.hasKey(this, tag)) {
            var text = T(tag)
            if (tag.startsWith("g_")) text = keepTogether(text)
            if (v is EditText) v.hint = text else if (v is TextView) v.text = text
        }
        if (v is TextView) {
            when {
                v is EditText -> {
                    Style.styleInput(this, v)
                    // Keep numeric and coded entries LTR. Their custom input connection
                    // also makes Backspace remove the first character when the cursor is
                    // at the visual left edge; station-name search keeps its normal direction.
                    if (v.id != R.id.actvStation) v.textDirection = View.TEXT_DIRECTION_LTR
                }
                tag != null && tag.startsWith("g_") -> { v.setTextSize(TypedValue.COMPLEX_UNIT_SP, Style.size(this, "size_title", 14f)); Style.font(this, v) }
                tag != null && tag.startsWith("l_") -> { val labelSize = if (tag == "l_iw" && !Lang.isFa(this)) 10f else Style.size(this, "size_label", 12f); v.setTextSize(TypedValue.COMPLEX_UNIT_SP, labelSize); Style.font(this, v) }
                tag == "menu" -> { v.setTextSize(TypedValue.COMPLEX_UNIT_SP, Style.size(this, "size_menu", 16f)); Style.font(this, v) }
                tag == "app_name" -> Style.font(this, v)
            }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) applyUiText(v.getChildAt(i))
    }


    /**
     * Soil-moisture depth labels must stay on one line on every screen size.
     * A shared text size is calculated from the narrowest label box so all
     * seven labels remain visually consistent on the current device.
     */
    private fun setupSoilMoistureLabels() {
        val tags = listOf("l_5cm", "l_10cm", "l_20cm", "l_30cm", "l_50cm", "l_70cm", "l_100cm")
        val labels = tags.mapNotNull { binding.secSoilM.findViewWithTag<TextView>(it) }

        labels.forEach { label ->
            label.minLines = 1
            label.maxLines = 1
            label.isSingleLine = true
            label.includeFontPadding = false
            label.ellipsize = null
        }

        binding.secSoilM.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) {
                binding.secSoilM.post { fitSoilMoistureLabelSize(tags) }
            }
        }
        binding.secSoilM.post { fitSoilMoistureLabelSize(tags) }
    }

    private fun fitSoilMoistureLabelSize(tags: List<String>) {
        val labels = tags.mapNotNull { binding.secSoilM.findViewWithTag<TextView>(it) }
        if (labels.size != tags.size || labels.any { it.width <= 0 }) return

        val baseSize = Style.size(this, "size_label", 13f)
        labels.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSize) }

        val availableWidth = labels.minOf {
            (it.width - it.paddingLeft - it.paddingRight).coerceAtLeast(1)
        }.toFloat()
        val widestText = labels.maxOf { it.paint.measureText(it.text.toString()) }
        if (availableWidth <= 0f || widestText <= 0f) return

        // Keep a small safety margin for font-rendering differences between devices.
        val scale = minOf(1f, availableWidth * 0.94f / widestText)
        val fittedSize = (baseSize * scale).coerceAtLeast(8f)
        labels.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, fittedSize) }
    }


    /**
     * Keeps the five station summary cards legible when they share one compact row.
     * Short labels are used here only; the full labels remain unchanged in Station settings.
     */
    private fun compactStationSummaryCards() {
        // Keep the same visual order in English, and mirror it for Persian (WMO at the right).
        findViewById<LinearLayout>(R.id.stationSummaryRow)?.layoutDirection =
            if (Lang.isFa(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

        val cards = listOf(
            Triple(R.id.cardWmo, "WMO", "WMO"),
            Triple(R.id.cardIcao, "ICAO", "ICAO"),
            Triple(R.id.cardElev, "ارتفاع", "Elev."),
            Triple(R.id.cardLat, "عرض N", "Lat N"),
            Triple(R.id.cardLon, "طول E", "Lon E")
        )
        cards.forEach { (cardId, faLabel, enLabel) ->
            val card = findViewById<LinearLayout>(cardId) ?: return@forEach
            val label = card.getChildAt(0) as? TextView ?: return@forEach
            val value = card.getChildAt(2) as? TextView ?: return@forEach

            label.text = if (Lang.isFa(this)) faLabel else enLabel
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            label.maxLines = 1
            label.ellipsize = android.text.TextUtils.TruncateAt.END

            value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            value.maxLines = 1
            value.ellipsize = android.text.TextUtils.TruncateAt.END
        }
    }

    /**
     * The English IW label uses a smaller font. Keep its reserved label area equal
     * to Day/Hour so the spinner field remains on the same horizontal baseline.
     */
    private fun alignWindIndicatorLabel() {
        if (Lang.isFa(this)) return
        binding.pageHome.post {
            val dayLabel = binding.pageHome.findViewWithTag<TextView>("l_day")
            val hourLabel = binding.pageHome.findViewWithTag<TextView>("l_hour")
            val iwLabel = binding.pageHome.findViewWithTag<TextView>("l_iw")
            val referenceHeight = maxOf(dayLabel?.height ?: 0, hourLabel?.height ?: 0)
            if (referenceHeight > 0 && iwLabel != null) {
                val params = iwLabel.layoutParams
                if (params.height != referenceHeight) {
                    params.height = referenceHeight
                    iwLabel.layoutParams = params
                }
            }
        }
    }

    // ------------------------------------------------------------ menu, language, about

    private fun setupMenu() {
        val open = { v: View ->
            val popup = PopupMenu(this, v, Gravity.NO_GRAVITY, 0, R.style.Widget_MetCode_PopupMenu)
            popup.menu.add(0, 5, 0, Td("menu_home", "Home", "خانه"))
            popup.menu.add(0, 6, 1, Td("menu_reports", "Saved reports", "گزارش‌های ذخیره‌شده"))
            popup.menu.add(0, 8, 1, Td("menu_minmax", "MinMax Report", "گزارش MinMax"))
            popup.menu.add(0, 4, 2, Td("menu_station", "Station settings", "تنظیمات ایستگاه"))
            popup.menu.add(0, 7, 3, Td("menu_dark", "Dark mode", "حالت شب"))
            popup.menu.add(0, 1, 4, T("menu_language"))
            popup.menu.add(0, 3, 5, Td("menu_update", "Update App", "به‌روزرسانی برنامه"))
            popup.menu.add(0, 2, 6, T("menu_about"))
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> showPageId(7)
                    2 -> showPageId(4)
                    3 -> showPageId(5)
                    4 -> showPageId(2)
                    5 -> showPageId(0)
                    6 -> showPageId(1)
                    7 -> showPageId(6)
                    8 -> showPageId(3)
                }
                true
            }
            popup.show()
        }
        binding.btnMenu.setOnClickListener { open(it) }
        binding.btnMenuStation.setOnClickListener { open(it) }
        binding.btnMenuReports.setOnClickListener { open(it) }
        binding.btnMenuMinMx.setOnClickListener { open(it) }
        binding.btnMenuAbout.setOnClickListener { open(it) }
        binding.btnMenuUpdate.setOnClickListener { open(it) }
        binding.btnMenuNight.setOnClickListener { open(it) }
        binding.btnMenuLanguage.setOnClickListener { open(it) }
    }

    private fun updateNightModePage(mode: String) {
        val selectedId = when (mode) {
            "off" -> binding.rbNightOff.id
            "on" -> binding.rbNightOn.id
            else -> binding.rbNightSystem.id
        }
        listOf(binding.rbNightOff, binding.rbNightOn, binding.rbNightSystem).forEach {
            it.isSelected = it.id == selectedId
        }
        val label = when (mode) {
            "off" -> T("night_option_off")
            "on" -> T("night_option_on")
            else -> T("night_option_system")
        }
        binding.tvNightCurrent.text = String.format(Locale.US, T("night_current"), label)
        binding.tvNightDescription.text = when (mode) {
            "off" -> T("night_desc_off")
            "on" -> T("night_desc_on")
            else -> T("night_desc_system")
        }
    }

    private fun setupPreferencePages() {
        binding.tvNightTitle.text = T("app_name")
        binding.tvNightCardTitle.text = T("night_card_title")
        binding.tvNightIntro.text = T("night_intro")
        binding.rbNightOff.text = T("night_option_off")
        binding.rbNightOn.text = T("night_option_on")
        binding.rbNightSystem.text = T("night_option_system")

        binding.tvLanguageTitle.text = T("app_name")
        binding.tvLanguageCardTitle.text = T("language_card_title")
        binding.tvLanguageIntro.text = T("language_intro")
        binding.rbLanguageEn.text = T("language_option_en")
        binding.rbLanguageFa.text = T("language_option_fa")
        binding.tvLanguageNote.text = T("language_note")

        listOf(
            binding.tvNightIntro, binding.tvNightCurrent, binding.tvNightDescription,
            binding.rbNightOff, binding.rbNightOn, binding.rbNightSystem,
            binding.tvLanguageIntro, binding.tvLanguageCurrent, binding.tvLanguageNote,
            binding.rbLanguageEn, binding.rbLanguageFa
        ).forEach { Style.font(this, it) }

        val nightMode = Appearance.get(this)
        binding.rgNightModes.check(
            when (nightMode) {
                "off" -> binding.rbNightOff.id
                "on" -> binding.rbNightOn.id
                else -> binding.rbNightSystem.id
            }
        )
        updateNightModePage(nightMode)
        binding.rgNightModes.setOnCheckedChangeListener { _, checkedId ->
            val selectedMode = when (checkedId) {
                binding.rbNightOff.id -> "off"
                binding.rbNightOn.id -> "on"
                binding.rbNightSystem.id -> "system"
                else -> return@setOnCheckedChangeListener
            }
            if (selectedMode != Appearance.get(this)) {
                Appearance.set(this, selectedMode)
                Appearance.apply(this)
            } else {
                updateNightModePage(selectedMode)
            }
        }

        val languageCode = Lang.get(this)
        binding.rgLanguage.check(if (languageCode == "fa") binding.rbLanguageFa.id else binding.rbLanguageEn.id)
        binding.rbLanguageEn.isSelected = languageCode == "en"
        binding.rbLanguageFa.isSelected = languageCode == "fa"
        binding.tvLanguageCurrent.text = String.format(
            Locale.US, T("language_current"),
            if (languageCode == "fa") T("language_option_fa") else T("language_option_en")
        )
        binding.rgLanguage.setOnCheckedChangeListener { _, checkedId ->
            val selectedCode = when (checkedId) {
                binding.rbLanguageEn.id -> "en"
                binding.rbLanguageFa.id -> "fa"
                else -> return@setOnCheckedChangeListener
            }
            binding.rbLanguageEn.isSelected = selectedCode == "en"
            binding.rbLanguageFa.isSelected = selectedCode == "fa"
            if (selectedCode != Lang.get(this)) {
                Lang.set(this, selectedCode)
                restartApp()
            }
        }
    }

    private fun checkForUpdates() {
        pendingUpdate = null
        downloadedUpdateFile = null
        binding.tvUpdateInstalled.text = String.format(Locale.US,
            Td("update_installed", "Installed version: %s", "نسخه نصب‌شده: %s"),
            Updater.currentVersion(this))
        binding.tvUpdateLatest.visibility = View.GONE
        binding.tvUpdateNotesTitle.visibility = View.GONE
        binding.tvUpdateNotes.visibility = View.GONE
        binding.btnDownloadUpdate.visibility = View.GONE
        binding.btnInstallUpdate.visibility = View.GONE
        binding.progressUpdate.visibility = View.GONE
        binding.tvUpdateProgress.visibility = View.GONE
        binding.progressUpdate.isIndeterminate = false
        binding.progressUpdate.progress = 0
        binding.btnCheckUpdate.isEnabled = false
        Updater.check(this, updateListener())
    }

    private fun updateListener() = object : Updater.Listener {
        override fun onChecking() {
            binding.btnCheckUpdate.isEnabled = false
            binding.tvUpdateStatus.text = Td("update_checking",
                "Checking GitHub for the latest release...", "در حال بررسی آخرین نسخه در GitHub...")
        }

        override fun onUpToDate(currentVersion: String) {
            binding.btnCheckUpdate.isEnabled = true
            binding.tvUpdateInstalled.text = String.format(Locale.US,
                Td("update_installed", "Installed version: %s", "نسخه نصب‌شده: %s"), currentVersion)
            binding.tvUpdateLatest.visibility = View.GONE
            binding.btnDownloadUpdate.visibility = View.GONE
            binding.btnInstallUpdate.visibility = View.GONE
            binding.progressUpdate.visibility = View.GONE
            binding.tvUpdateProgress.visibility = View.GONE
            binding.tvUpdateStatus.text = Td("update_up_to_date",
                "You are using the latest version of MetCode.",
                "نسخه نصب‌شده هواکد به‌روز است.")
        }

        override fun onUpdateAvailable(info: Updater.UpdateInfo) {
            pendingUpdate = info
            binding.btnCheckUpdate.isEnabled = true
            binding.tvUpdateLatest.text = String.format(Locale.US,
                Td("update_latest", "Latest version: %s", "آخرین نسخه: %s"), info.tag)
            binding.tvUpdateLatest.visibility = View.VISIBLE
            binding.tvUpdateStatus.text = Td("update_available",
                "A newer version is available. Download it below.",
                "نسخه جدیدی منتشر شده است. برای دریافت آن، دکمه دانلود را بزنید.")
            binding.tvUpdateNotes.text = info.notes.trim()
            val hasNotes = info.notes.isNotBlank()
            binding.tvUpdateNotesTitle.visibility = if (hasNotes) View.VISIBLE else View.GONE
            binding.tvUpdateNotes.visibility = if (hasNotes) View.VISIBLE else View.GONE
            binding.btnDownloadUpdate.visibility = View.VISIBLE
            binding.btnDownloadUpdate.isEnabled = true
            binding.btnInstallUpdate.visibility = View.GONE
            binding.progressUpdate.visibility = View.GONE
            binding.tvUpdateProgress.visibility = View.GONE
        }

        override fun onDownloadStarted() {
            binding.btnCheckUpdate.isEnabled = false
            binding.btnDownloadUpdate.isEnabled = false
            binding.btnDownloadUpdate.visibility = View.GONE
            binding.btnInstallUpdate.visibility = View.GONE
            binding.progressUpdate.visibility = View.VISIBLE
            binding.progressUpdate.isIndeterminate = true
            binding.tvUpdateProgress.visibility = View.VISIBLE
            binding.tvUpdateProgress.text = Td("update_download_start",
                "Preparing download...", "آماده‌سازی دانلود...")
            binding.tvUpdateStatus.text = Td("update_downloading",
                "Downloading the update...", "در حال دانلود به‌روزرسانی...")
        }

        override fun onDownloadProgress(downloadedBytes: Long, totalBytes: Long) {
            binding.progressUpdate.visibility = View.VISIBLE
            binding.tvUpdateProgress.visibility = View.VISIBLE
            if (totalBytes > 0L) {
                val percent = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                binding.progressUpdate.isIndeterminate = false
                binding.progressUpdate.progress = percent
                binding.tvUpdateProgress.text = String.format(Locale.US,
                    Td("update_progress", "%1\$d%% • %2\$s / %3\$s", "%1\$d%% • %2\$s / %3\$s"),
                    percent, updateBytes(downloadedBytes), updateBytes(totalBytes))
            } else {
                binding.progressUpdate.isIndeterminate = true
                binding.tvUpdateProgress.text = String.format(Locale.US,
                    Td("update_progress_unknown", "Downloaded %s", "%s دانلود شده"),
                    updateBytes(downloadedBytes))
            }
        }

        override fun onDownloadReady(file: File) {
            downloadedUpdateFile = file
            binding.btnCheckUpdate.isEnabled = true
            binding.progressUpdate.isIndeterminate = false
            binding.progressUpdate.progress = 100
            binding.tvUpdateProgress.text = String.format(Locale.US,
                Td("update_progress", "%1\$d%% • %2\$s / %3\$s", "%1\$d%% • %2\$s / %3\$s"),
                100, updateBytes(file.length()), updateBytes(file.length()))
            binding.tvUpdateStatus.text = Td("update_ready",
                "Download complete. The update is ready to install.",
                "دانلود کامل شد. نسخه جدید آماده نصب است.")
            binding.btnDownloadUpdate.visibility = View.GONE
            binding.btnInstallUpdate.visibility = View.VISIBLE
        }

        override fun onFailure(reason: String) {
            binding.btnCheckUpdate.isEnabled = true
            binding.progressUpdate.visibility = View.GONE
            binding.tvUpdateProgress.visibility = View.GONE
            binding.tvUpdateStatus.text = when (reason) {
                "no_repo" -> Td("update_no_repo", "The update source is not configured.",
                    "منبع دریافت به‌روزرسانی تنظیم نشده است.")
                "no_apk" -> Td("update_no_apk", "A newer release was found, but it has no APK file.",
                    "نسخه جدید پیدا شد، اما فایل APK به آن پیوست نشده است.")
                "bad_checksum" -> Td("update_bad_checksum", "Download verification failed. The update was cancelled.",
                    "بررسی صحت فایل دانلودشده ناموفق بود؛ نصب لغو شد.")
                "bad_file" -> Td("update_bad_file", "The downloaded file is not a valid update for MetCode.",
                    "فایل دانلودشده یک به‌روزرسانی معتبر برای هواکد نیست.")
                "same_code" -> Td("update_same_code", "This APK is not newer than the installed version.",
                    "شماره ساخت این فایل از نسخه نصب‌شده جدیدتر نیست.")
                else -> Td("update_failed", "Update failed. Check your internet connection and try again.",
                    "به‌روزرسانی ناموفق بود. اتصال اینترنت را بررسی کنید و دوباره تلاش کنید.")
            }
            if (pendingUpdate != null && downloadedUpdateFile == null) {
                binding.btnDownloadUpdate.visibility = View.VISIBLE
                binding.btnDownloadUpdate.isEnabled = true
            }
        }
    }

    private fun updateBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> bytes.toString() + " B"
    }

    // ------------------------------------------- dropdowns with descriptions (app language)

    private fun setupChoices() {
        val w = minOf((320 * resources.displayMetrics.density).toInt(), resources.displayMetrics.widthPixels - (24 * resources.displayMetrics.density).toInt())
        fun fill(sp: Spinner, items: List<Choice>, icons: String? = null, centerSelected: Boolean = true) {
            sp.adapter = ChoiceAdapter(this, items, icons, centerSelected)
            sp.dropDownWidth = w
        }
        fill(binding.spA3, Choices.a3, "a3")
        fill(binding.spE, Choices.e, "e")
        fill(binding.spEPrime, Choices.ePrime, "eprime")
        fill(binding.spH, Choices.h, centerSelected = true)
        fill(binding.spWW, Choices.ww, "ww")
        fill(binding.spWW2, Choices.ww, "ww")
        fill(binding.spWW3, Choices.ww, "ww")
        fill(binding.spIW, Choices.iw)
        fill(binding.spIR, Choices.ir)
        fill(binding.spIX, Choices.ix)
        fill(binding.spW1, Choices.past, "past")
        fill(binding.spW2, Choices.past, "past")
        fun plain(
            sp: Spinner,
            items: List<String>,
            icons: String? = null,
            followAppDirection: Boolean = false,
            centerSelected: Boolean = true
        ) {
            val keep = sp.selectedItemPosition
            sp.adapter = StyledArrayAdapter(
                this, items, iconDir = icons,
                followAppDirection = followAppDirection,
                centerSelected = centerSelected
            )
            if (keep in items.indices) sp.setSelection(keep)
        }
        plain(
            binding.spN,
            resources.getStringArray(R.array.n_values).toList(),
            "n",
            followAppDirection = true,
            centerSelected = true
        )
        binding.spVisUnit.adapter = StyledArrayAdapter(this, resources.getStringArray(R.array.vis_units).toList(), R.layout.spinner_item_compact)
        binding.spVisUnit.setSelection(0)
        for (sp in layerTypeSpinners) {
            plain(
                sp,
                resources.getStringArray(R.array.cloud_types).toList(),
                followAppDirection = true,
                centerSelected = true
            )
        }
        fill(binding.spTotalSnow, Choices.totalSnow)
        fill(binding.spFresh, Choices.freshSnow)
    }

    // ------------------------------------------------------------ pages, info cards, required fields, cloud rule

    private fun setupUi() {
        binding.root.viewTreeObserver.addOnGlobalLayoutListener {
            val r = Rect()
            binding.root.getWindowVisibleDisplayFrame(r)
            val screen = binding.root.rootView.height
            val keyboardOpen = screen - r.bottom > screen * 0.15
                        // Collapse the navigation bar while the keyboard is open.
            // INVISIBLE would keep its height and leave an empty gap above the IME.
            binding.bottomNav.visibility = if (keyboardOpen) View.GONE else View.VISIBLE
        }
        binding.spNh.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (!isRestoringReport) { updateCloudDerived(); scheduleRefresh() }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        binding.btnRefresh.setOnClickListener {
            animateRefreshIcon(binding.btnRefresh)
            refreshHomeReport()
        }
        binding.chipStation.setOnClickListener { showPage(false); binding.actvStation.requestFocus() }
        binding.navHome.setOnClickListener { showPage(true) }
        binding.navStation.setOnClickListener { showPage(false) }
        binding.navUpdate.setOnClickListener { showPageId(5) }
        binding.navAbout.setOnClickListener { showPageId(4) }
        // wind direction boxes: type it or pick 000 ... 360, 099 (variable) or "/" from the list; wind speed up to 0.4 means calm = 000
        val wd = (200 * resources.displayMetrics.density).toInt()
        for (f in listOf(binding.etDd, binding.etMaxWindDd, binding.etMaxGustDd, binding.etMmMaxDd)) {
            f.setAdapter(DirectionAdapter(this))
            f.threshold = 100000
            f.dropDownWidth = wd
            applyDropdownPopupBackground(f)
            enableArrowDropdown(f)
        }
        fun calm(ff: EditText, dd: AutoCompleteTextView) {
            var auto = false
            ff.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val v = ff.num() ?: return
                    if (v <= 0.4) { if (dd.text.toString() != "000") dd.setText("000"); auto = true }
                    else if (auto && dd.text.toString() == "000") { dd.setText(""); auto = false }
                }
            })
        }
        calm(binding.etFf, binding.etDd); calm(binding.etMaxWindFf, binding.etMaxWindDd)
        calm(binding.etMaxGustFf, binding.etMaxGustDd); calm(binding.etMmMaxFf, binding.etMmMaxDd)
        // T12 and the three earlier pressures have a long hint (for example "Temp 02:00 UTC"): a little smaller text so it fits
        for (f in listOf(binding.etT12, binding.etP1, binding.etP2, binding.etP3)) f.setTextSize(TypedValue.COMPLEX_UNIT_SP, Style.size(this, "size_input", 14f) - 2f)
        setupMinMx()
        binding.btnSaveStation.setOnClickListener { saveStation() }
        setupStationCatalogUpdate()
        binding.navReports.setOnClickListener { showPageId(1) }
        binding.tvNavReports.text = Td("nav_reports", "Reports", "گزارش‌ها")
        binding.btnSaveReport.text = Td("btn_save_report", "Save report", "ذخیره گزارش")
        binding.btnSaveReport.setOnClickListener { saveReport(false) }
        binding.btnCompleteFromLast.text = Td("btn_complete", "Complete report based on last report", "تکمیل گزارش بر اساس آخرین گزارش")
        binding.btnCompleteFromLast.setOnClickListener { completeFromLast() }
        setupReports()
        binding.btnSaveStation.text = Td("btn_save", "Save changes", "ذخیره تغییرات")
        binding.btnCopySynop.setOnClickListener { saveReport(true); copyText("SYNOP", currentSynop) }
        binding.btnCopyMetar.setOnClickListener { saveReport(true); copyText("METAR", currentMetar) }
        binding.tvStationTitle.text = Td("g_station", "Station settings", "تنظیمات ایستگاه")
        binding.tvNavHome.text = Td("nav_home", "Home", "خانه")
        binding.tvNavStation.text = Td("nav_station", "Station", "ایستگاه")
        binding.tvNavUpdate.text = Td("nav_update", "Update", "به‌روزرسانی")
        binding.tvNavAbout.text = T("menu_about")
        binding.tvAboutTitle.text = T("menu_about")
        binding.tvAboutContent.text = T("about_text")
        Style.font(this, binding.tvAboutContent)
        Linkify.addLinks(binding.tvAboutContent, Linkify.EMAIL_ADDRESSES or Linkify.WEB_URLS)
        binding.tvAboutContent.movementMethod = android.text.method.LinkMovementMethod.getInstance()
        binding.tvAboutContent.setLinkTextColor(ContextCompat.getColor(this, R.color.primary))
        binding.tvAboutVersion.text = String.format(Locale.US,
            if (Lang.isFa(this)) "نسخه %s" else "Version %s",
            AppVersion.get(this))
        Style.font(this, binding.tvAboutVersion)
        binding.tvUpdateTitle.text = T("app_name")
        binding.tvUpdateCardTitle.text = Td("menu_update", "Update App", "به‌روزرسانی برنامه")
        binding.tvUpdateInstalled.text = String.format(Locale.US,
            Td("update_installed", "Installed version: %s", "نسخه نصب‌شده: %s"),
            Updater.currentVersion(this))
        binding.tvUpdateStatus.text = Td("update_status_idle",
            "Check whether a newer version of MetCode is available.",
            "برای بررسی انتشار نسخه جدید هواکد، دکمه زیر را بزنید.")
        binding.tvUpdateNotesTitle.text = Td("update_notes", "Release notes", "شرح تغییرات نسخه")
        binding.btnCheckUpdate.text = Td("update_check", "Check for updates", "بررسی به‌روزرسانی برنامه")
        binding.btnDownloadUpdate.text = Td("update_download", "Download update", "دانلود به‌روزرسانی")
        binding.btnInstallUpdate.text = Td("update_install", "Install update", "نصب به‌روزرسانی")
        setupPreferencePages()
        binding.btnCheckUpdate.setOnClickListener { checkForUpdates() }
        binding.btnDownloadUpdate.setOnClickListener {
            val update = pendingUpdate
            if (update != null) {
                binding.btnDownloadUpdate.isEnabled = false
                downloadedUpdateFile = null
                Updater.download(this, update, updateListener())
            }
        }
        binding.btnInstallUpdate.setOnClickListener {
            val file = downloadedUpdateFile
            when {
                file == null -> binding.tvUpdateStatus.text = Td("update_install_missing",
                    "Download the update before installing it.", "ابتدا فایل به‌روزرسانی را دانلود کنید.")
                else -> when (Updater.install(this, file)) {
                    Updater.InstallResult.STARTED -> binding.tvUpdateStatus.text = Td("update_opening_installer",
                        "Opening the Android installer...", "در حال باز کردن نصب‌کننده اندروید...")
                    Updater.InstallResult.NEEDS_PERMISSION -> binding.tvUpdateStatus.text = Td("update_allow_install",
                        "Allow MetCode to install unknown apps in Android settings, then tap Install update again.",
                        "در تنظیمات اندروید اجازه نصب برنامه‌های ناشناس را به هواکد بدهید؛ سپس دوباره «نصب به‌روزرسانی» را بزنید.")
                    Updater.InstallResult.FAILED -> binding.tvUpdateStatus.text = Td("update_install_failed",
                        "Android could not open the installer. Try again.", "اندروید نتوانست نصب‌کننده را باز کند. دوباره تلاش کنید.")
                }
            }
        }
        Style.font(this, binding.tvUpdateStatus)
        Style.font(this, binding.tvUpdateNotes)
        Style.font(this, binding.tvUpdateInstalled)
        Style.font(this, binding.tvUpdateLatest)
        Style.font(this, binding.tvUpdateNotesTitle)
        binding.btnCopySynop.text = Td("copy_synop", "Copy SYNOP", "کپی SYNOP")
        binding.btnCopyMetar.text = Td("copy_metar", "Copy METAR", "کپی METAR")

        // cloud height: type the metres, or open the list (WMO table 1677) with the arrow; the code is shown under the box
        val w = (320 * resources.displayMetrics.density).toInt()
        val captions = listOf(binding.tvCloud1Code, binding.tvCloud2Code, binding.tvCloud3Code, binding.tvCloud4Code)
        for (i in 0 until 4) {
            val f = layerHeightFields[i]
            f.setAdapter(HeightAdapter(this))
            f.threshold = 100000
            f.dropDownWidth = w
            applyDropdownPopupBackground(f)
            enableArrowDropdown(f)
            f.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val hm = f.int()
                    captions[i].text = if (hm == null) "" else "hshs " + "%02d".format(CloudTypes.hshsCode(hm))
                }
            })
        }
        showPage(true)
    }

    /** Applies the same day/night popup surface used by all report dropdowns. */
    private fun applyDropdownPopupBackground(field: AutoCompleteTextView) {
        field.setDropDownBackgroundDrawable(
            ContextCompat.getDrawable(this, R.color.popup_bg)
        )
    }

    /** Tapping the arrow at the end of the box opens its list; tapping elsewhere lets you type. */
    private fun enableArrowDropdown(field: AutoCompleteTextView) {
        field.setOnTouchListener { v, ev ->
            if (ev.action == MotionEvent.ACTION_UP) {
                val arrow = (v as TextView).compoundDrawablesRelative[2]
                val reach = (arrow?.bounds?.width() ?: 0) + (16 * resources.displayMetrics.density).toInt()
                val rtl = v.layoutDirection == View.LAYOUT_DIRECTION_RTL
                val hit = if (rtl) ev.x <= v.paddingLeft + reach else ev.x >= v.width - v.paddingRight - reach
                if (hit) {
                    (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
                    field.showDropDown()
                    v.performClick()
                    return@setOnTouchListener true
                }
            }
            false
        }
    }

    private fun showPage(home: Boolean) = showPageId(if (home) 0 else 2)

    /** Keeps the selected historical month/year while editing a saved report. */
    private fun reportTimeCalendar(day: Int, hour: Int, hoursBack: Int): Calendar {
        val year = editingReportYear
        val month = editingReportMonth
        if (year == null || month == null) return history.timeKey(day, hour, hoursBack).second

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.clear()
        cal.set(Calendar.YEAR, year)
        cal.set(Calendar.MONTH, month - 1)
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.DAY_OF_MONTH, day.coerceIn(1, cal.getActualMaximum(Calendar.DAY_OF_MONTH)))
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.HOUR_OF_DAY, -hoursBack)
        return cal
    }

    /** 0 = Home, 1 = Reports, 2 = Station, 3 = MinMax, 4 = About, 5 = Update, 6 = Night, 7 = Language. */
    private fun showPageId(id: Int) {
        if (id != 3 && editingReportKind == "minmax") {
            editingReportId = null
            editingReportKind = null
            editingReportYear = null
            editingReportMonth = null
            editingSnapshotVersion = 1
            editingMinMaxIsMinimum = null
            editingMinMaxWindowStartMillis = null
            editingMinMaxWindowEndMillis = null
            preserveSavedCodes = false
            preservedMinMxCode = ""
            minMaxPageWindowKey = null
            lastAutoMinMaxDay = null
            lastAutoMinMaxHour = null
        }
        show(binding.pageHome, id == 0)
        show(binding.pageReports, id == 1)
        show(binding.pageStation, id == 2)
        show(binding.pageMinMx, id == 3)
        show(binding.pageAbout, id == 4)
        show(binding.pageUpdate, id == 5)
        show(binding.pageNight, id == 6)
        show(binding.pageLanguage, id == 7)
        show(binding.codePanel, id == 0)
        show(binding.codePanelMm, id == 3)
        // These actions belong to the Home editor only, not Reports or Station.
        show(binding.btnSaveReport, id == 0)
        show(binding.btnCopySynop, id == 0)
        show(binding.btnCopyMetar, id == 0)
        binding.navHome.isSelected = id == 0
        binding.navReports.isSelected = id == 1
        binding.navStation.isSelected = id == 2
        binding.navMinMx.isSelected = id == 3
        binding.navUpdate.isSelected = id == 5
        binding.navAbout.isSelected = id == 4
        if (id == 1) refreshReportList()
        if (id == 3) updateMinMxPage()
    }

    /** Removes the WMO suffix from a station's display name without changing its stored identity. */
    private fun stationNameOnly(name: String): String {
        val index = StationData.names.indexOf(name)
        val wmo = StationData.wmo.getOrNull(index)?.takeIf { it.isNotBlank() } ?: return name
        val suffix = " - $wmo"
        return if (name.endsWith(suffix)) name.dropLast(suffix.length) else name
    }

    /** Station values shown on the Home cards and in the header chip. */
    private fun updateInfoCards() {
        fun v(f: EditText) = f.text.toString().trim().ifEmpty { "\u2014" }
        binding.tvElev.text = v(binding.etHeight)
        binding.tvLat.text = v(binding.etLatN)
        binding.tvLon.text = v(binding.etLonE)
        binding.tvIcao.text = v(binding.etMetarCode)
        binding.tvWmo.text = v(binding.etSynopCode)
        binding.tvStationChip.text = if (selectedStationName.isEmpty()) Td("chip_hint", "Select a station", "انتخاب ایستگاه") else stationNameOnly(selectedStationName)
    }

    /** A red border marks a box the codes cannot be built without; it goes away once the box (or its alternative) is filled. */
    private fun updateRequired() {
        fun req(v: View, missing: Boolean) = v.setBackgroundResource(if (missing) R.drawable.bg_field_required else R.drawable.bg_field)
        fun blank(f: EditText) = f.text.isNullOrBlank()
        // station: the name chip on the main page (and the search box on the station page) until a station is chosen
        val noStation = selectedStationName.isEmpty()
        binding.chipStation.setBackgroundResource(if (noStation) R.drawable.bg_chip_required else R.drawable.bg_chip)
        req(binding.actvStation, noStation)
        // pressure: QFE, or the barometer reading with its attached thermometer
        val noQfe = blank(binding.etQFE)
        req(binding.etQFE, noQfe && (blank(binding.etBarPress) || blank(binding.etBarTemp)))
        req(binding.etBarPress, noQfe && blank(binding.etBarPress))
        req(binding.etBarTemp, noQfe && blank(binding.etBarTemp))
        // wind, and the pressure tendency (calculated from the three earlier pressures)
        req(binding.etDd, blank(binding.etDd))
        req(binding.etFf, blank(binding.etFf))
        req(binding.spA3.parent as View, spinnerText(binding.spA3) == "/")
        val hasPpp3 = binding.etPpp3.num() != null
        req(binding.etPpp3, !hasPpp3)
        // Either enter ppp3 directly, or provide the earlier QFE values for automatic calculation.
        req(binding.etP1, !hasPpp3 && blank(binding.etP1))
        req(binding.etP2, !hasPpp3 && blank(binding.etP2))
        req(binding.etP3, !hasPpp3 && blank(binding.etP3))
        fun shown(f: EditText) = (f.parent as View).visibility == View.VISIBLE
        req(binding.etR1h, binding.secRainGroup.visibility == View.VISIBLE && shown(binding.etR1h) && blank(binding.etR1h))
        req(binding.etR6h, binding.secRainGroup.visibility == View.VISIBLE && shown(binding.etR6h) && blank(binding.etR6h))
        req(binding.etR24h, binding.secRain24Group.visibility == View.VISIBLE && blank(binding.etR24h))
        // horizontal visibility
        req(binding.etVis, binding.etVis.num() == null)
        // temperature: T12, dry bulb, and wet bulb or humidity
        req(binding.etT12, blank(binding.etT12))
        req(binding.etDry, blank(binding.etDry))
        val noHumidity = blank(binding.etWet) && blank(binding.etRH)
        req(binding.etWet, noHumidity)
        req(binding.etRH, noHumidity)
    }

    // ------------------------------------------------------------ MinMax report from saved SYNOP observations

    private data class MinMaxPeriod(
        val endpoint: Report?,
        val reports: List<Report>,
        val isMinimum: Boolean,
        val referenceTime: Calendar,
        val windowStart: Calendar,
        val windowEnd: Calendar
    )

    private fun minMaxCalendarKey(calendar: Calendar): Long =
        (((calendar.get(Calendar.YEAR) * 100L + calendar.get(Calendar.MONTH) + 1) * 100L +
            calendar.get(Calendar.DAY_OF_MONTH)) * 100L + calendar.get(Calendar.HOUR_OF_DAY))

    private fun minMaxTemperature(report: Report): Double? =
        report.dry ?: parseNumber(report.fields.optString("etDry"))

    /**
     * Selects the active window from the device's current instant, interpreted in UTC.
     * The device's display timezone is therefore irrelevant:
     * maximum = [11:00, 21:00) UTC; minimum = [21:00, 11:00) UTC on the next day.
     *
     * When a saved MinMax report is being edited, its stored UTC window is used
     * instead of changing the report to whichever window is active today.
     */
    private fun activeMinMaxPeriod(): MinMaxPeriod {
        val utc = TimeZone.getTimeZone("UTC")
        val nowUtc = Calendar.getInstance(utc)
        val editingSavedMinMax = editingReportKind == "minmax" && editingReportId != null

        val referenceTime = if (editingSavedMinMax) {
            Calendar.getInstance(utc).apply {
                clear()
                set(Calendar.YEAR, editingReportYear ?: nowUtc.get(Calendar.YEAR))
                set(Calendar.MONTH, (editingReportMonth ?: (nowUtc.get(Calendar.MONTH) + 1)) - 1)
                set(Calendar.DAY_OF_MONTH, (binding.etDay.int() ?: nowUtc.get(Calendar.DAY_OF_MONTH))
                    .coerceIn(1, 31))
                set(Calendar.HOUR_OF_DAY, binding.etHour.int()?.takeIf { it in 0..23 }
                    ?: nowUtc.get(Calendar.HOUR_OF_DAY))
            }
        } else {
            nowUtc
        }

        val defaultWindow = MinMaxWindowSelector.forUtcInstant(referenceTime.timeInMillis)
        val selectedIsMinimum = if (editingSavedMinMax) {
            editingMinMaxIsMinimum ?: defaultWindow.isMinimum
        } else {
            defaultWindow.isMinimum
        }

        val hour = referenceTime.get(Calendar.HOUR_OF_DAY)
        val window = when {
            !selectedIsMinimum -> MinMaxWindow(false, 0, 11, 0, 21)
            hour >= 21 -> MinMaxWindow(true, 0, 21, 1, 11)
            else -> MinMaxWindow(true, -1, 21, 0, 11)
        }

        val calculatedStart = (referenceTime.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, window.startDayOffset)
            set(Calendar.HOUR_OF_DAY, window.startHour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val calculatedEnd = (referenceTime.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, window.endDayOffset)
            set(Calendar.HOUR_OF_DAY, window.endHour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val windowStart = if (editingSavedMinMax && editingMinMaxWindowStartMillis != null) {
            Calendar.getInstance(utc).apply { timeInMillis = editingMinMaxWindowStartMillis!! }
        } else calculatedStart
        val windowEnd = if (editingSavedMinMax && editingMinMaxWindowEndMillis != null) {
            Calendar.getInstance(utc).apply { timeInMillis = editingMinMaxWindowEndMillis!! }
        } else calculatedEnd

        val allReports = if (selectedStationName.isBlank()) {
            emptyList()
        } else {
            ReportStore.load(this)
                .filter { it.station == selectedStationName && it.kind == "synop" }
                .sortedBy { it.sortKey }
        }
        val startKey = minMaxCalendarKey(windowStart)
        val endKey = minMaxCalendarKey(windowEnd)
        val windowReports = allReports.filter {
            it.sortKey >= startKey && it.sortKey < endKey
        }
        val temperatureReports = windowReports.filter { minMaxTemperature(it) != null }
        val extremeReport = if (selectedIsMinimum) {
            temperatureReports.minByOrNull { minMaxTemperature(it)!! }
        } else {
            temperatureReports.maxByOrNull { minMaxTemperature(it)!! }
        }

        return MinMaxPeriod(
            endpoint = extremeReport,
            reports = windowReports,
            isMinimum = selectedIsMinimum,
            referenceTime = referenceTime,
            windowStart = windowStart,
            windowEnd = windowEnd
        )
    }

    private fun setupMinMx() {
        binding.navMinMx.setOnClickListener { showPageId(3) }
        binding.tvNavMinMx.text = "MinMax"
        binding.tvMinMxTitle.text = Td("mm_title", "MinMax Report", "گزارش MinMax")
        binding.tvMmDayLabel.text = Td("mm_day", "Day", "روز")
        binding.tvMmHourLabel.text = Td("mm_hour", "Hour (UTC)", "ساعت (UTC)")
        binding.tvMmRegionLabel.text = Td("mm_region_icao", "Provincial centre ICAO", "کد ICAO مرکز استان")
        binding.tvMmT05.text = Td("mm_t05", "Minimum report", "گزارش کمینه")
        binding.tvMmT12.text = Td("mm_t12", "Maximum report", "گزارش بیشینه")
        binding.tvMmNone.text = Td("mm_none", "Select a station to prepare a MinMax report.", "برای تهیه گزارش کمینه/بیشینه، ابتدا ایستگاه را انتخاب کنید.")
        binding.tvMmL1.text = Td("mm_maxrh", "Max Humidity (%)", "بیشینهٔ رطوبت (%)")
        binding.tvMmL2.text = Td("mm_minrh", "Min Humidity (%)", "کمینهٔ رطوبت (%)")
        binding.tvMmL3.text = Td("mm_mint", "Min Temp (°C)", "کمینهٔ دما (°C)")
        binding.tvMmL4.text = Td("mm_maxff", "Max Wind Speed (m/s)", "بیشینهٔ سرعت باد (m/s)")
        binding.tvMmL5.text = Td("mm_maxdd", "Max Wind Direction (°)", "جهت بیشینهٔ باد (°)")
        binding.tvMmL6.text = Td("mm_maxt", "Max Temp (°C)", "بیشینهٔ دما (°C)")
        binding.btnMmSave.text = Td("btn_save_report", "Save report", "ذخیره گزارش")
        binding.btnMmCopy.text = Td("mm_copy", "Copy MinMax", "کپی MinMax")
        binding.btnRefreshMinMx.setOnClickListener {
            animateRefreshIcon(binding.btnRefreshMinMx)
            refreshMinMaxReport()
        }
        binding.btnMmSave.setOnClickListener { saveMinMx(false) }
        binding.btnMmCopy.setOnClickListener { saveMinMx(true); copyText("MinMax", minMxCode()) }
        val w = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!isRestoringReport) {
                    preserveSavedCodes = false
                    preservedMinMxCode = ""
                }
                binding.tvMinMxOut.text = minMxCode()
                updateMinMaxRequired(activeMinMaxPeriod().isMinimum)
            }
        }
        for (f in listOf(binding.etMmMaxRh, binding.etMmMinRh, binding.etMmMinT, binding.etMmMaxFf, binding.etMmMaxDd, binding.etMmMaxT, binding.etMmRegionIcao, binding.etMmDay, binding.etMmHour)) f.addTextChangedListener(w)
    }

    /**
     * Keeps the shared UTC date and provincial-centre fields inside the active MinMax card.
     * The same views move between the two card content containers, preserving their values
     * and the listeners already attached to the fields.
     */
    private fun moveMinMaxHeaderFields(isMinimum: Boolean) {
        val target = if (isMinimum) binding.secMm05Body else binding.secMm12Body
        val fields = binding.mmHeaderFields
        if (fields.parent !== target) {
            (fields.parent as? ViewGroup)?.removeView(fields)
            target.addView(fields, 0)
        }
    }

    /** Displays the form for the UTC window that is active on the device right now. */
    private fun updateMinMxPage() {
        val period = activeMinMaxPeriod()
        val isMinimum = period.isMinimum
        val hasTemperature = period.reports.any { minMaxTemperature(it) != null }

        val windowKey = listOf(
            selectedStationName,
            minMaxCalendarKey(period.windowStart).toString(),
            minMaxCalendarKey(period.windowEnd).toString(),
            if (isMinimum) "min" else "max"
        ).joinToString("|")
        val windowChanged = minMaxPageWindowKey != windowKey

        // Do not carry manually entered values from a previous station or UTC window.
        if (minMaxPageWindowKey != null &&
            windowChanged &&
            editingReportKind != "minmax"
        ) {
            listOf(
                binding.etMmMaxRh, binding.etMmMinRh, binding.etMmMinT,
                binding.etMmMaxFf, binding.etMmMaxDd, binding.etMmMaxT
            ).forEach { setField(it, "") }
            autoFilled.clear()
            preserveSavedCodes = false
            preservedMinMxCode = ""
        }
        minMaxPageWindowKey = windowKey
        updateMinMaxRegionCodeForStation()

        // Keep the correct form visible even before the first SYNOP of this window is saved.
        show(binding.secMm05, isMinimum)
        show(binding.secMm12, !isMinimum)
        moveMinMaxHeaderFields(isMinimum)
        show(binding.tvMmNone, selectedStationName.isBlank())

        val reportUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = if (isMinimum) period.windowEnd.timeInMillis else period.windowStart.timeInMillis
            set(Calendar.HOUR_OF_DAY, if (isMinimum) 5 else 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val automaticDay = reportUtc.get(Calendar.DAY_OF_MONTH).toString()
        val automaticHour = reportUtc.get(Calendar.HOUR_OF_DAY).toString()
        val currentDay = binding.etMmDay.text.toString()
        val currentHour = binding.etMmHour.text.toString()

        if (editingReportKind != "minmax") {
            val shouldUpdateDay = windowChanged ||
                (lastAutoMinMaxDay != null && currentDay == lastAutoMinMaxDay) ||
                (lastAutoMinMaxDay == null && currentDay.isBlank())
            val shouldUpdateHour = windowChanged ||
                (lastAutoMinMaxHour != null && currentHour == lastAutoMinMaxHour) ||
                (lastAutoMinMaxHour == null && currentHour.isBlank())

            if (shouldUpdateDay) setField(binding.etMmDay, automaticDay)
            if (shouldUpdateHour) setField(binding.etMmHour, automaticHour)
            if (shouldUpdateDay) lastAutoMinMaxDay = automaticDay
            if (shouldUpdateHour) lastAutoMinMaxHour = automaticHour
        } else {
            // Keep the saved report's own day and hour while it is being edited.
            lastAutoMinMaxDay = null
            lastAutoMinMaxHour = null
        }

        binding.tvMmHour.text = when {
            selectedStationName.isBlank() ->
                Td("mm_period", "Select a station to begin.", "برای شروع، ابتدا ایستگاه را انتخاب کنید.")
            hasTemperature ->
                Td("mm_saved_values", "Values are displayed based on saved reports.", "مقادیر بر اساس گزارش‌های ذخیره‌شده نمایش داده می‌شوند.")
            else -> ""
        }
        autofillMinMx(period)
        updateMinMaxRequired(isMinimum)
        binding.tvMinMxOut.text = minMxCode()
    }

    /**
     * Suggests the provincial-centre identifier from the selected station's province.
     * A value entered manually is retained when the station changes; an earlier
     * automatically-filled value is replaced with the new province's default.
     */
    private fun updateMinMaxRegionCodeForStation() {
        if (lastAutoMinMaxRegionStation == selectedStationName) return
        val index = StationData.names.indexOf(selectedStationName)
        val suggested = StationData.provinceCenterIcao.getOrNull(index).orEmpty()
        val current = binding.etMmRegionIcao.text.toString().trim().uppercase(Locale.US)
        val previousWasAutomatic = lastAutoMinMaxRegionCode != null &&
            current == lastAutoMinMaxRegionCode
        if (current.isBlank() || previousWasAutomatic) {
            setField(binding.etMmRegionIcao, suggested)
        }
        lastAutoMinMaxRegionStation = selectedStationName
        lastAutoMinMaxRegionCode = suggested
    }

    private fun autoFillBox(key: String, f: EditText, value: String?) {
        val cur = f.text.toString()
        if (cur.isBlank() || cur == autoFilled[key]) {
            if (value != null) { f.setText(value); autoFilled[key] = value } else { if (cur.isNotBlank()) f.setText(""); autoFilled.remove(key) }
        }
    }

    /** Fills only the selected report from its own trailing 24-hour saved-SYNOP window. */
    private fun autofillMinMx(period: MinMaxPeriod?) {
        if (period == null) {
            autoFillBox("mmMaxRh", binding.etMmMaxRh, null)
            autoFillBox("mmMinRh", binding.etMmMinRh, null)
            autoFillBox("mmMinT", binding.etMmMinT, null)
            autoFillBox("mmMaxT", binding.etMmMaxT, null)
            autoFillBox("mmMaxFf", binding.etMmMaxFf, null)
            autoFillBox("mmMaxDd", binding.etMmMaxDd, null)
            return
        }

        fun num(r: Report, key: String): Double? = parseNumber(r.fields.optString(key))
        val temps = period.reports.mapNotNull { minMaxTemperature(it) }
        if (period.isMinimum) {
            val humidities = period.reports.mapNotNull {
                (num(it, "rh") ?: num(it, "etRH"))?.takeIf { value -> value in 0.0..100.0 }
            }
            val maxWind = period.reports.mapNotNull { report ->
                (num(report, "ff") ?: num(report, "etFf"))?.let { speed -> report to speed }
            }.maxByOrNull { it.second }

            autoFillBox("mmMinT", binding.etMmMinT, temps.minOrNull()?.f1())
            autoFillBox("mmMaxRh", binding.etMmMaxRh, humidities.maxOrNull()?.f1())
            autoFillBox("mmMinRh", binding.etMmMinRh, humidities.minOrNull()?.f1())
            autoFillBox("mmMaxFf", binding.etMmMaxFf, maxWind?.second?.f1())
            autoFillBox("mmMaxDd", binding.etMmMaxDd,
                maxWind?.first?.let { num(it, "dd") ?: num(it, "etDd") }?.let { "%03d".format(Locale.US, it.toInt()) })
            autoFillBox("mmMaxT", binding.etMmMaxT, null)
        } else {
            autoFillBox("mmMaxT", binding.etMmMaxT, temps.maxOrNull()?.f1())
            autoFillBox("mmMinT", binding.etMmMinT, null)
            autoFillBox("mmMaxRh", binding.etMmMaxRh, null)
            autoFillBox("mmMinRh", binding.etMmMinRh, null)
            autoFillBox("mmMaxFf", binding.etMmMaxFf, null)
            autoFillBox("mmMaxDd", binding.etMmMaxDd, null)
        }
    }

    /** Highlights the values required to build a complete MinMax bulletin header and temperature group. */
    private fun updateMinMaxRequired(isMinimum: Boolean) {
        fun req(view: View, missing: Boolean) {
            view.setBackgroundResource(if (missing) R.drawable.bg_field_required else R.drawable.bg_field)
        }
        val region = binding.etMmRegionIcao.text.toString().trim().uppercase(Locale.US)
        req(binding.etMmRegionIcao, !region.matches(Regex("[A-Z0-9]{4}")))
        val period = activeMinMaxPeriod()
        val monthBase = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = if (period.isMinimum) period.windowEnd.timeInMillis else period.windowStart.timeInMillis
        }
        val day = binding.etMmDay.int()
        req(binding.etMmDay, day == null || day !in 1..monthBase.getActualMaximum(Calendar.DAY_OF_MONTH))
        req(binding.etMmHour, binding.etMmHour.int()?.let { it in 0..23 } != true)
        req(
            if (isMinimum) binding.etMmMinT else binding.etMmMaxT,
            (if (isMinimum) binding.etMmMinT else binding.etMmMaxT).num() == null
        )

        // The minimum report also requires both humidity values and the maximum wind group.
        req(binding.etMmMaxRh, isMinimum && binding.etMmMaxRh.num() == null)
        req(binding.etMmMinRh, isMinimum && binding.etMmMinRh.num() == null)
        req(binding.etMmMaxFf, isMinimum && binding.etMmMaxFf.num() == null)
        req(binding.etMmMaxDd, isMinimum && binding.etMmMaxDd.int() == null)
    }

    /** Builds only the code groups belonging to the currently selected Min or Max report. */
    private fun minMxCode(): String {
        if (preserveSavedCodes && editingReportKind == "minmax" && preservedMinMxCode.isNotEmpty()) return preservedMinMxCode
        if (selectedStationName.isBlank()) return ""
        val period = activeMinMaxPeriod()
        val wmo = binding.etSynopCode.text.toString().trim().ifEmpty { "/////" }
        fun rh(prefix: String, f: EditText) =
            f.num()?.let { prefix + "%03d".format(Math.round(it).toInt().coerceIn(0, 100)) }
                ?: (prefix.take(1) + "////")

        val groups = if (period.isMinimum) {
            listOf(
                binding.etMmMinT.num()?.let { SynopEncoder.groupTmin(it) } ?: "2////",
                rh("30", binding.etMmMaxRh),
                rh("40", binding.etMmMinRh),
                "5" + (binding.etMmMaxDd.int()?.let {
                    if (it == 99) "99" else "%02d".format(Math.round(it / 10.0).toInt())
                } ?: "//") +
                    (binding.etMmMaxFf.int()?.let { "%02d".format(it.coerceIn(0, 99)) } ?: "//")
            )
        } else {
            listOf(binding.etMmMaxT.num()?.let { SynopEncoder.groupTmax(it) } ?: "1////")
        }
        val regionIcao = binding.etMmRegionIcao.text.toString().trim().uppercase(Locale.US)
            .takeIf { it.matches(Regex("[A-Z0-9]{4}")) }
        val reportDay = binding.etMmDay.int()?.takeIf { it in 1..31 }
        val reportHour = binding.etMmHour.int()?.takeIf { it in 0..23 }
        val heading = buildList {
            add("MMIR43")
            regionIcao?.let { add(it) }
            if (reportDay != null && reportHour != null) {
                add("%02d%02d00".format(Locale.US, reportDay, reportHour))
            }
        }.joinToString(" ")
        return "$heading\n$wmo ${groups.joinToString(" ")}=\nNNNN"
    }

    private fun saveMinMx(quiet: Boolean): Boolean {
        val period = activeMinMaxPeriod()
        val requiredTemperature = if (period.isMinimum) binding.etMmMinT.num() else binding.etMmMaxT.num()
        // Keep the reporting month/year from the active window, but use the editable day and hour.
        val source = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = if (period.isMinimum) period.windowEnd.timeInMillis else period.windowStart.timeInMillis
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val enteredDay = binding.etMmDay.int()
        val enteredHour = binding.etMmHour.int()
        val maxDayInMonth = source.getActualMaximum(Calendar.DAY_OF_MONTH)
        val dateTimeValid = enteredDay != null && enteredDay in 1..maxDayInMonth &&
            enteredHour != null && enteredHour in 0..23
        if (dateTimeValid) {
            source.set(Calendar.DAY_OF_MONTH, enteredDay)
            source.set(Calendar.HOUR_OF_DAY, enteredHour)
        }
        val code = minMxCode()
        val regionValid = binding.etMmRegionIcao.text.toString().trim()
            .uppercase(Locale.US).matches(Regex("[A-Z0-9]{4}"))
        updateMinMaxRequired(period.isMinimum)
        if (selectedStationName.isBlank() || !regionValid || !dateTimeValid ||
            requiredTemperature == null || code.isBlank()) {
            if (!quiet) Toast.makeText(this,
                Td("mm_save_missing_temperature",
                    "Select a station and enter the minimum or maximum temperature before saving.",
                    "برای ذخیرهٔ گزارش، ایستگاه و مقدار دمای کمینه یا بیشینه را مشخص کنید."),
                Toast.LENGTH_SHORT).show()
            return false
        }

        val sameReportKind = editingReportKind == "minmax"
        val id = if (sameReportKind) editingReportId ?: System.currentTimeMillis() else System.currentTimeMillis()
        val snapshotVersion = if (sameReportKind) editingSnapshotVersion else 1
        val fields = snapshotFields()
            .put("_snapshotVersion", snapshotVersion)
            .put("_minmaxIsMinimum", period.isMinimum)
            .put("_minmaxWindowStartMillis", period.windowStart.timeInMillis)
            .put("_minmaxWindowEndMillis", period.windowEnd.timeInMillis)
            .put("_minmaxRegionIcao", binding.etMmRegionIcao.text.toString().trim().uppercase(Locale.US))
        ReportStore.upsert(this, Report(
            id, selectedStationName,
            source.get(Calendar.YEAR), source.get(Calendar.MONTH) + 1,
            source.get(Calendar.DAY_OF_MONTH), source.get(Calendar.HOUR_OF_DAY),
            code, "", null, null, fields, "minmax"
        ))
        if (binding.pageReports.visibility == View.VISIBLE) refreshReportList()
        if (!quiet) Toast.makeText(this, Td("report_saved", "Report saved", "گزارش ذخیره شد"), Toast.LENGTH_SHORT).show()
        return true
    }

    // ------------------------------------------------------------ saved reports

    /** Captures editable values from the Home and MinMx forms, keyed by their view IDs. */
    private fun snapshotFields(): JSONObject {
        val o = JSONObject()
        fun capture(view: View) {
            if (view.id != View.NO_ID) {
                try {
                    val key = resources.getResourceEntryName(view.id)
                    when (view) {
                        is Spinner -> o.put(key, spinnerText(view))
                        is EditText -> o.put(key, view.text.toString())
                        is CheckBox -> o.put(key, view.isChecked)
                    }
                } catch (_: Exception) {}
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) capture(view.getChildAt(i))
            }
        }
        capture(binding.pageHome)
        capture(binding.pageMinMx)

        // Keep the original keys for compatibility with older saved-report features.
        o.put("vis", binding.etVis.text.toString()).put("visUnit", spinnerText(binding.spVisUnit)).put("vertVis", binding.etVertVis.text.toString())
        o.put("rh", binding.etRH.text.toString()).put("dd", binding.etDd.text.toString()).put("ff", binding.etFf.text.toString())
        o.put("ix", spinnerText(binding.spIX))
            .put("ww", spinnerText(binding.spWW))
            .put("ww2", spinnerText(binding.spWW2))
            .put("ww3", spinnerText(binding.spWW3))
            .put("w1", spinnerText(binding.spW1))
            .put("w2", spinnerText(binding.spW2))
        o.put("n", spinnerText(binding.spN)).put("h", spinnerText(binding.spH))
        for (i in 0 until 4) {
            o.put("c${i + 1}v", spinnerText(layerValueSpinners[i]))
                .put("c${i + 1}t", spinnerText(layerTypeSpinners[i]))
                .put("c${i + 1}h", layerHeightFields[i].text.toString())
        }
        o.put("_primaryIsRH", primaryIsRH)
        o.put("_manualTendency", manualTendency)
        return o
    }

    /** Saves the report on screen (an older one of the same station and hour is replaced). */
    private fun saveReport(quiet: Boolean): Boolean {
        val day = binding.etDay.int()
        val hour = binding.etHour.int()?.takeIf { it in 0..23 }
        if (selectedStationName.isEmpty() || day == null || hour == null || !currentSynop.contains("NNNN")) {
            if (!quiet) Toast.makeText(this, Td("report_no", "Select a station and fill in the report first", "ابتدا ایستگاه را انتخاب و گزارش را تکمیل کنید"), Toast.LENGTH_SHORT).show()
            return false
        }
        val c = reportTimeCalendar(day, hour, 0)
        val sameReportKind = editingReportKind == "synop"
        val id = if (sameReportKind) editingReportId ?: System.currentTimeMillis() else System.currentTimeMillis()
        val snapshotVersion = if (sameReportKind) editingSnapshotVersion else 1
        val fields = snapshotFields().put("_snapshotVersion", snapshotVersion)
        ReportStore.upsert(this, Report(id, selectedStationName, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
            c.get(Calendar.DAY_OF_MONTH), hour, currentSynop, currentMetar, binding.etDry.num(), binding.etQFE.num(), fields))
        // Keep the editing identity only for a report explicitly opened from Saved Reports.
        // New reports at a later hour must be stored as separate records.
        if (!quiet) Toast.makeText(this, Td("report_saved", "Report saved", "گزارش ذخیره شد"), Toast.LENGTH_SHORT).show()
        return true
    }

    /** Fills only visibility, present weather, N, h and the cloud layers from the newest saved report of this station. */
    private fun completeFromLast() {
        val last = ReportStore.last(ReportStore.load(this), selectedStationName)
        if (last == null) {
            Toast.makeText(this, Td("report_none", "There is no saved report yet", "هنوز گزارشی ذخیره نشده است"), Toast.LENGTH_SHORT).show()
            return
        }
        val o = last.fields
        val unit = o.optString("visUnit", "km")
        visInMeters = unit == "m"                    // so the unit box does not convert the value a second time
        setSpinnerValue(binding.spVisUnit, unit)
        binding.etVis.setText(o.optString("vis"))
        setSpinnerValue(binding.spIX, o.optString("ix", "2"))
        applyIxLock()
        setSpinnerValue(binding.spWW, o.optString("ww", "00"))
        setSpinnerValue(binding.spWW2, o.optString("ww2", "00"))
        setSpinnerValue(binding.spWW3, o.optString("ww3", "00"))
        if (binding.spW1.isEnabled) {
            setSpinnerValue(binding.spW1, o.optString("w1"))
            setSpinnerValue(binding.spW2, o.optString("w2"))
        }
        setSpinnerValue(binding.spN, o.optString("n", "0"))
        onNChanged()
        binding.etVertVis.setText(o.optString("vertVis"))
        if (binding.spH.isEnabled) setSpinnerValue(binding.spH, o.optString("h", "/"))
        for (i in 0 until 4) {
            setSpinnerValue(layerValueSpinners[i], o.optString("c${i + 1}v", "-"))
            applyLayerEnable(i)
            setSpinnerValue(layerTypeSpinners[i], o.optString("c${i + 1}t", "-"))
            layerHeightFields[i].setText(o.optString("c${i + 1}h"))
        }
        updateCloudDerived()
        scheduleRefresh()
        Toast.makeText(this, Td("report_completed", "Completed from the last report", "از آخرین گزارش تکمیل شد"), Toast.LENGTH_SHORT).show()
    }

    private fun setupReports() {
        binding.tvReportsTitle.text = Td("reports_title", "Saved reports", "گزارش‌های ذخیره‌شده")
        binding.tvReportsEmpty.text = Td("reports_empty", "No saved reports found", "گزارشی پیدا نشد")
        binding.etFYear.hint = Td("f_year", "Year", "سال")
        binding.etFMonth.hint = Td("f_month", "Month", "ماه")
        binding.etFDay.hint = Td("f_day", "Day", "روز")
        binding.etFHour.hint = Td("f_hour", "Hour", "ساعت")
        val w = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { refreshReportList() }
        }
        for (f in listOf(binding.etFYear, binding.etFMonth, binding.etFDay, binding.etFHour)) f.addTextChangedListener(w)
    }

    /** The list below the search boxes: newest first, filtered by the year, month, day and hour that are typed. */
    private fun refreshReportList() {
        val y = binding.etFYear.int(); val mo = binding.etFMonth.int(); val d = binding.etFDay.int(); val h = binding.etFHour.int()
        val list = ReportStore.load(this)
            .filter { (y == null || it.year == y) && (mo == null || it.month == mo) && (d == null || it.day == d) && (h == null || it.hour == h) }
            .sortedByDescending { it.sortKey }
        binding.llReports.removeAllViews()
        show(binding.tvReportsEmpty, list.isEmpty())
        val dp = resources.displayMetrics.density
        for (r in list.take(200)) {
            val minMaxLabel = if (r.kind == "minmax") {
                val isMinimum = if (r.fields.has("_minmaxIsMinimum")) {
                    r.fields.optBoolean("_minmaxIsMinimum")
                } else {
                    r.synop.substringBefore("=").trim().split(Regex("\\s+"))
                        .getOrNull(1)?.startsWith("2") == true
                }
                if (isMinimum) Td("mm_t05", "Minimum report", "گزارش کمینه")
                else Td("mm_t12", "Maximum report", "گزارش بیشینه")
            } else ""
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
                isClickable = true
                setOnClickListener { editReport(r) }
                setOnLongClickListener {
                    confirmDeleteReport(r)
                    true
                }
            }
            card.addView(TextView(this).apply {
                val kindSuffix = if (minMaxLabel.isNotEmpty()) "   ·   $minMaxLabel" else ""
                text = "%04d/%02d/%02d   %02d:00 UTC   ·   %s%s".format(
                    r.year, r.month, r.day, r.hour, r.station, kindSuffix
                )
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.primary)); setTypeface(typeface, Typeface.BOLD); textSize = 14f
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            })
            for (code in listOf(r.synop, r.metar)) card.addView(TextView(this).apply {
                text = code.replace("\nNNNN", "").replace('\n', ' ')
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_dark)); typeface = Typeface.MONOSPACE; textSize = 11f
                layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_LTR
                setPadding(0, (4 * dp).toInt(), 0, 0)
            })
            binding.llReports.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt()) })
        }
    }

    private fun restoreSnapshotTree(view: View, fields: JSONObject) {
        if (view.id != View.NO_ID) {
            try {
                val key = resources.getResourceEntryName(view.id)
                if (fields.has(key)) {
                    when (view) {
                        is Spinner -> setSpinnerValue(view, fields.optString(key))
                        is EditText -> setField(view, fields.optString(key))
                        is CheckBox -> view.isChecked = fields.optBoolean(key, false)
                    }
                }
            } catch (_: Exception) {}
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) restoreSnapshotTree(view.getChildAt(i), fields)
        }
    }

    /** Restores reports written by older versions, before complete form snapshots were saved. */
    private fun restoreLegacySnapshot(fields: JSONObject) {
        fun text(field: EditText, viewKey: String, oldKey: String) {
            if (!fields.has(viewKey) && fields.has(oldKey)) setField(field, fields.optString(oldKey))
        }
        fun spinner(field: Spinner, viewKey: String, oldKey: String) {
            if (!fields.has(viewKey) && fields.has(oldKey)) setSpinnerValue(field, fields.optString(oldKey))
        }
        text(binding.etVis, "etVis", "vis")
        text(binding.etVertVis, "etVertVis", "vertVis")
        text(binding.etRH, "etRH", "rh")
        text(binding.etDd, "etDd", "dd")
        text(binding.etFf, "etFf", "ff")
        spinner(binding.spVisUnit, "spVisUnit", "visUnit")
        spinner(binding.spIX, "spIX", "ix")
        spinner(binding.spWW, "spWW", "ww")
        spinner(binding.spWW2, "spWW2", "ww2")
        spinner(binding.spWW3, "spWW3", "ww3")
        spinner(binding.spW1, "spW1", "w1")
        spinner(binding.spW2, "spW2", "w2")
        spinner(binding.spN, "spN", "n")
        spinner(binding.spH, "spH", "h")
        for (i in 0 until 4) {
            val n = i + 1
            if (!fields.has("spCloud${n}Value") && fields.has("c${n}v")) setSpinnerValue(layerValueSpinners[i], fields.optString("c${n}v"))
            if (!fields.has("spCloud${n}Type") && fields.has("c${n}t")) setSpinnerValue(layerTypeSpinners[i], fields.optString("c${n}t"))
            if (!fields.has("etCloud${n}Height") && fields.has("c${n}h")) setField(layerHeightFields[i], fields.optString("c${n}h"))
        }
    }

    private fun loadStationForReport(name: String) {
        val changed = selectedStationName != name
        selectedStationName = name
        binding.actvStation.setText(stationNameOnly(name), false)
        val index = StationData.names.indexOf(name)
        if (changed && index >= 0) {
            selectedHeight = StationData.heightsM[index]
            setField(binding.etHeight, selectedHeight.toString())
            setField(binding.etLonE, StationData.lonE[index].toString())
            setField(binding.etLatN, StationData.latN[index].toString())
            setField(binding.etSynopCode, codeStore.getSynopCode(name).ifEmpty { StationData.wmo[index] })
            setField(binding.etMetarCode, codeStore.getMetarCode(name).ifEmpty { StationData.icao[index] })
        }
        binding.etHeight.num()?.let { selectedHeight = it }
        binding.etLatN.num()?.let {
            selectedLatDeg = kotlin.math.floor(it)
            selectedLatMin = (it - selectedLatDeg) * 60.0
        }
        updateInfoCards()
    }

    /**
     * Restores the four cloud layers after N has rebuilt their value adapters.
     *
     * The generic snapshot restore runs before onNChanged(), while each cloud
     * amount Spinner may still contain only "-". Restoring those values at
     * that point silently fails. This second pass runs after the adapters have
     * been rebuilt from the saved total cloud amount.
     */
    private fun restoreCloudLayerSnapshot(fields: JSONObject) {
        val captions = listOf(
            binding.tvCloud1Code, binding.tvCloud2Code,
            binding.tvCloud3Code, binding.tvCloud4Code
        )

        for (i in 0 until 4) {
            val n = i + 1
            val amountKey = "spCloud${n}Value"
            val typeKey = "spCloud${n}Type"
            val heightKey = "etCloud${n}Height"

            val amount = if (fields.has(amountKey)) fields.optString(amountKey)
                else fields.optString("c${n}v", "-")
            val type = if (fields.has(typeKey)) fields.optString(typeKey)
                else fields.optString("c${n}t", "-")
            val height = if (fields.has(heightKey)) fields.optString(heightKey)
                else fields.optString("c${n}h", "")

            setSpinnerValue(layerValueSpinners[i], amount)
            applyLayerEnable(i)

            if (layerTypeSpinners[i].isEnabled) {
                setSpinnerValue(layerTypeSpinners[i], type)
            }
            if (layerHeightFields[i].isEnabled) {
                setField(layerHeightFields[i], height)
                val heightM = parseNumber(height)?.roundToInt()
                captions[i].text = heightM?.let { "hshs " + "%02d".format(CloudTypes.hshsCode(it)) } ?: ""
            } else {
                captions[i].text = ""
            }
        }
    }

    /** Opens a selected saved report in the matching editor page instead of showing an edit dialog. */
    private fun editReport(r: Report) {
        editingReportId = r.id
        editingReportKind = r.kind
        editingReportYear = r.year
        editingReportMonth = r.month
        editingSnapshotVersion = r.fields.optInt("_snapshotVersion", 0)
        editingMinMaxIsMinimum = if (r.kind == "minmax") {
            if (r.fields.has("_minmaxIsMinimum")) {
                r.fields.optBoolean("_minmaxIsMinimum")
            } else {
                r.synop.substringBefore("=").trim().split(Regex("\\s+"))
                    .getOrNull(1)?.startsWith("2") == true
            }
        } else null
        editingMinMaxWindowStartMillis = if (r.fields.has("_minmaxWindowStartMillis")) {
            r.fields.optLong("_minmaxWindowStartMillis")
        } else null
        editingMinMaxWindowEndMillis = if (r.fields.has("_minmaxWindowEndMillis")) {
            r.fields.optLong("_minmaxWindowEndMillis")
        } else null
        preserveSavedCodes = editingSnapshotVersion == 0
        preservedMinMxCode = if (r.kind == "minmax" && preserveSavedCodes) r.synop else ""
        autoFilled.clear()

        isRestoringReport = true
        try {
            loadStationForReport(r.station)
            restoreSnapshotTree(binding.pageHome, r.fields)
            restoreLegacySnapshot(r.fields)
            restoreSnapshotTree(binding.pageMinMx, r.fields)

            setField(binding.etDay, r.day.toString())
            setField(binding.etHour, r.hour.toString())
            if (!r.fields.has("etDry")) setField(binding.etDry, r.dry?.f1() ?: "")
            if (!r.fields.has("etQFE")) setField(binding.etQFE, r.qfe?.f1() ?: "")
            if (!r.fields.has("spIR")) setSpinnerValue(binding.spIR, irForHour(r.hour).toString())
            if (!r.fields.has("spIW")) setSpinnerValue(binding.spIW, "1")
            visInMeters = spinnerText(binding.spVisUnit) == "m"
            primaryIsRH = r.fields.optBoolean("_primaryIsRH", binding.etRH.num() != null && binding.etWet.num() == null)
            manualTendency = r.fields.optBoolean("_manualTendency", binding.etPpp3.num() != null)

            binding.tvReportType.text = if (r.hour in 0..23) typeNameForHour(r.hour) else ""
            applyIxLock()
            applyHourSections(r.hour)
            onNChanged()
            restoreCloudLayerSnapshot(r.fields)
            for (i in 0 until 4) applyLayerEnable(i)
            updateCloudDerived()
            showPageId(if (r.kind == "minmax") 3 else 0)
        } finally {
            isRestoringReport = false
        }

        if (r.kind == "minmax") {
            if (preserveSavedCodes && r.synop.isNotBlank()) binding.tvMinMxOut.text = r.synop
        } else {
            currentSynop = r.synop
            currentMetar = r.metar
            refreshCodes()
        }
        Toast.makeText(this, Td("report_loaded", "Report opened for editing", "گزارش برای ویرایش باز شد"), Toast.LENGTH_SHORT).show()
    }

    private fun confirmDeleteReport(r: Report) {
        AlertDialog.Builder(this)
            .setTitle(Td("delete", "Delete", "حذف"))
            .setMessage(Td("report_delete_confirm", "Delete this saved report?", "این گزارش ذخیره‌شده حذف شود؟"))
            .setPositiveButton(Td("delete", "Delete", "حذف")) { _, _ ->
                ReportStore.delete(this, r.id)
                refreshReportList()
            }
            .setNegativeButton(T("close"), null)
            .show()
    }

    // ------------------------------------------------------------ keeping the station settings

    private fun stationPrefs() = getSharedPreferences("metcode_station", MODE_PRIVATE)

    /** "Save changes" on the station page: the station and its values are kept for the next time the app opens. */
    private fun saveStation() {
        stationPrefs().edit()
            .putString("name", selectedStationName)
            .putString("height", binding.etHeight.text.toString())
            .putString("lat", binding.etLatN.text.toString())
            .putString("lon", binding.etLonE.text.toString())
            .putString("wmo", binding.etSynopCode.text.toString())
            .putString("icao", binding.etMetarCode.text.toString())
            .commit()
        Toast.makeText(this, Td("saved", "Saved", "ذخیره شد"), Toast.LENGTH_SHORT).show()
    }

    private fun restoreStation() {
        val p = stationPrefs()
        val name = p.getString("name", "") ?: ""
        if (name.isEmpty()) return
        selectedStationName = name
        binding.actvStation.setText(stationNameOnly(name), false)
        binding.etHeight.setText(p.getString("height", ""))
        binding.etLatN.setText(p.getString("lat", ""))
        binding.etLonE.setText(p.getString("lon", ""))
        binding.etSynopCode.setText(p.getString("wmo", ""))
        binding.etMetarCode.setText(p.getString("icao", ""))
    }

    /** Highest cloud amount (oktas) among the entered layers of one category (CL, CM or CH). */
    private fun categoryOktas(layers: List<CloudTypes.CloudLayer>, cat: CloudCategory): Int =
        layers.mapNotNull { l ->
            val k = CloudTypes.amountToOktas(l.amount)
            if (k != null && k > 0 && CloudTypes.legend[l.typeLabel]?.category == cat) k else null
        }.maxOrNull() ?: 0

    /** CM and CH as written in the code: "/" when low cloud covers 8/8 (CM and CH hidden), or medium cloud covers 8/8 (CH hidden). */
    private fun cloudDigits(layers: List<CloudTypes.CloudLayer>, d: CloudTypes.DerivedCloudGroup): Pair<String, String> {
        val low = categoryOktas(layers, CloudCategory.CL)
        val medium = categoryOktas(layers, CloudCategory.CM)
        val cm = if (low == 8) "/" else d.cm.toString()
        val ch = if (low == 8 || medium == 8) "/" else d.ch.toString()
        return cm to ch
    }

    private fun cloud8(d: CloudTypes.DerivedCloudGroup, layers: List<CloudTypes.CloudLayer>): String {
        val (cm, ch) = cloudDigits(layers, d)
        val nh = spinnerText(binding.spNh).ifEmpty { d.nh.toString() }
        return "8$nh${d.cl}$cm$ch"
    }

    // ----------------------------------------------------- live code refresh plumbing

    private fun scheduleRefresh() {
        if (isRestoringReport) return
        // Editing report-search filters must not invalidate the code of the report being edited.
        if (binding.pageReports.visibility != View.VISIBLE) {
            preserveSavedCodes = false
            preservedMinMxCode = ""
        }
        handler.removeCallbacks(refreshRunnable)
        handler.postDelayed(refreshRunnable, 40)
    }

    private fun attachRefreshWatchers(v: View) {
        if (v is EditText) {
            v.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { scheduleRefresh() }
            })
        } else if (v is ViewGroup) {
            for (i in 0 until v.childCount) attachRefreshWatchers(v.getChildAt(i))
        }
    }

    private fun setupSimpleSpinners() {
        val l = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (!isRestoringReport) scheduleRefresh()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        for (s in listOf(binding.spH, binding.spE, binding.spEPrime, binding.spA3, binding.spWW, binding.spWW2, binding.spWW3, binding.spW1, binding.spW2, binding.spIW, binding.spTotalSnow, binding.spFresh)) s.onItemSelectedListener = l
        binding.spIR.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (!isRestoringReport) {
                    applyHourSections(binding.etHour.int())
                    scheduleRefresh()
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        binding.spIX.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (!isRestoringReport) { applyIxLock(); scheduleRefresh() }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    private fun copyText(label: String, text: String) {
        if (!text.contains("NNNN")) {
            Toast.makeText(this, T("toast_no_code"), Toast.LENGTH_SHORT).show()
            return
        }
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, fmt("toast_copied", label), Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------------ station

    private fun setupStation() {
        val displayNames = StationData.names.map(::stationNameOnly)
        stationAdapter = StationNameAdapter(this, displayNames)
        binding.actvStation.threshold = 1
        binding.actvStation.setAdapter(stationAdapter)
        val stationDropDownWidth = minOf(
            (320 * resources.displayMetrics.density).toInt(),
            resources.displayMetrics.widthPixels - (24 * resources.displayMetrics.density).toInt()
        )
        binding.actvStation.setDropDownWidth(stationDropDownWidth)
        applyDropdownPopupBackground(binding.actvStation)
        binding.actvStation.setOnClickListener {
            if (!binding.actvStation.isPopupShowing) {
                stationAdapter.filter.filter("") { binding.actvStation.showDropDown() }
            }
        }
        binding.actvStation.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && !binding.actvStation.isPopupShowing) {
                stationAdapter.filter.filter("") { binding.actvStation.showDropDown() }
            }
        }
        binding.actvStation.setOnItemClickListener { _, _, position, _ ->
            val stationIndex = stationAdapter.sourceIndexAt(position) ?: return@setOnItemClickListener
            val name = StationData.names.getOrNull(stationIndex) ?: return@setOnItemClickListener
            loadStationForReport(name)
            autofillFromHistory()
            handle(Trigger.BAR)
            scheduleRefresh()
        }
        binding.llStationSearchRow.layoutDirection = if (Lang.isFa(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        binding.btnLocateStation.contentDescription = T("gps_button_description")
        binding.btnLocateStation.setOnClickListener { requestStationByGps() }
        binding.etSynopCode.addTextChangedListener(watcher {
            if (selectedStationName.isNotEmpty()) codeStore.setSynopCode(selectedStationName, binding.etSynopCode.text.toString())
        })
        binding.etMetarCode.addTextChangedListener(watcher {
            if (selectedStationName.isNotEmpty()) codeStore.setMetarCode(selectedStationName, binding.etMetarCode.text.toString())
        })
    }

    /** Configures the bilingual manual updater shown on the Station settings page. */
    private fun setupStationCatalogUpdate() {
        stationCatalogUpdater = StationCatalogUpdater(this)
        Style.font(this, binding.btnUpdateStationList)
        Style.font(this, binding.tvStationUpdateStatus)
        binding.btnUpdateStationList.text = T("station_list_update")
        binding.tvStationUpdateStatus.text = stationCatalogLastUpdatedLabel()
        binding.btnUpdateStationList.setOnClickListener {
            if (stationCatalogUpdateRunning) return@setOnClickListener

            stationCatalogUpdateRunning = true
            val previousRecord = StationData.recordForName(selectedStationName)
            binding.btnUpdateStationList.isEnabled = false
            binding.btnUpdateStationList.alpha = 0.6f
            binding.btnUpdateStationList.text = T("station_list_updating")
            binding.tvStationUpdateStatus.text = T("station_list_checking")

            stationCatalogUpdater.update { result ->
                stationCatalogUpdateRunning = false
                binding.btnUpdateStationList.isEnabled = true
                binding.btnUpdateStationList.alpha = 1f
                binding.btnUpdateStationList.text = T("station_list_update")

                when (result.status) {
                    StationCatalogUpdateStatus.UPDATED -> {
                        refreshStationCatalogAfterUpdate(previousRecord)
                        binding.tvStationUpdateStatus.text =
                            String.format(Locale.US, T("station_list_update_success"), result.stationCount) +
                                "\n" + stationCatalogLastUpdatedLabel(result.timestampMillis)
                    }
                    StationCatalogUpdateStatus.UNCHANGED -> {
                        refreshStationCatalogAfterUpdate(previousRecord)
                        binding.tvStationUpdateStatus.text =
                            String.format(Locale.US, T("station_list_update_unchanged"), result.stationCount) +
                                "\n" + stationCatalogLastUpdatedLabel(result.timestampMillis)
                    }
                    StationCatalogUpdateStatus.FAILED -> {
                        binding.tvStationUpdateStatus.text =
                            T("station_list_update_failed") + "\n" + stationCatalogLastUpdatedLabel()
                    }
                }
            }
        }
    }

    private fun stationCatalogLastUpdatedLabel(
        timestampMillis: Long = stationCatalogUpdater.lastUpdatedAt()
    ): String {
        if (timestampMillis <= 0L) return T("station_list_builtin")
        val formatted = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            .format(Date(timestampMillis))
        return String.format(Locale.US, T("station_list_last_updated"), formatted)
    }

    /**
     * Refreshes the search list and preserves the current station and manually edited values.
     * WMO is the stable identity, so renamed records can still be matched.
     */
    private fun refreshStationCatalogAfterUpdate(previousRecord: StationRecord?) {
        stationAdapter.replaceNames(StationData.names.map(::stationNameOnly))
        if (previousRecord == null) return

        val updatedRecord = StationData.recordForWmo(previousRecord.wmo) ?: return
        val oldName = previousRecord.name
        val wasSelected = selectedStationName == oldName
        val savedSynopCode = codeStore.getSynopCode(oldName)
        val savedMetarCode = codeStore.getMetarCode(oldName)

        if (updatedRecord.name != oldName) {
            if (savedSynopCode.isNotBlank() && codeStore.getSynopCode(updatedRecord.name).isBlank()) {
                codeStore.setSynopCode(updatedRecord.name, savedSynopCode)
            }
            if (savedMetarCode.isNotBlank() && codeStore.getMetarCode(updatedRecord.name).isBlank()) {
                codeStore.setMetarCode(updatedRecord.name, savedMetarCode)
            }
            if (wasSelected) {
                selectedStationName = updatedRecord.name
                binding.actvStation.setText(stationNameOnly(updatedRecord.name), false)
            }
        }

        val prefs = stationPrefs()
        if ((prefs.getString("name", "") ?: "") == oldName) {
            val editor = prefs.edit().putString("name", updatedRecord.name)
            val storedHeight = prefs.getString("height", "")?.toDoubleOrNull()
            val storedLat = prefs.getString("lat", "")?.toDoubleOrNull()
            val storedLon = prefs.getString("lon", "")?.toDoubleOrNull()
            if (storedHeight != null && abs(storedHeight - previousRecord.elevationM) < 0.0001) {
                editor.putString("height", updatedRecord.elevationM.toString())
            }
            if (storedLat != null && abs(storedLat - previousRecord.latitude) < 0.000001) {
                editor.putString("lat", updatedRecord.latitude.toString())
            }
            if (storedLon != null && abs(storedLon - previousRecord.longitude) < 0.000001) {
                editor.putString("lon", updatedRecord.longitude.toString())
            }
            if ((prefs.getString("wmo", "") ?: "") == previousRecord.wmo) {
                editor.putString("wmo", updatedRecord.wmo)
            }
            if ((prefs.getString("icao", "") ?: "").equals(previousRecord.icao, true)) {
                editor.putString("icao", updatedRecord.icao)
            }
            editor.apply()
        }

        if (wasSelected) {
            if (binding.etHeight.num()?.let { abs(it - previousRecord.elevationM) < 0.0001 } == true) {
                setField(binding.etHeight, updatedRecord.elevationM.toString())
            }
            if (binding.etLatN.num()?.let { abs(it - previousRecord.latitude) < 0.000001 } == true) {
                setField(binding.etLatN, updatedRecord.latitude.toString())
            }
            if (binding.etLonE.num()?.let { abs(it - previousRecord.longitude) < 0.000001 } == true) {
                setField(binding.etLonE, updatedRecord.longitude.toString())
            }
            if (binding.etSynopCode.text.toString().trim() == previousRecord.wmo && savedSynopCode.isBlank()) {
                setField(binding.etSynopCode, updatedRecord.wmo)
            }
            if (binding.etMetarCode.text.toString().trim().equals(previousRecord.icao, true) && savedMetarCode.isBlank()) {
                setField(binding.etMetarCode, updatedRecord.icao)
            }
            selectedHeight = binding.etHeight.num() ?: selectedHeight
            binding.etLatN.num()?.let {
                selectedLatDeg = kotlin.math.floor(it)
                selectedLatMin = (it - selectedLatDeg) * 60.0
            }
            lastAutoMinMaxRegionStation = null
            updateMinMaxRegionCodeForStation()
            updateInfoCards()
            scheduleRefresh()
        }
    }

    // ------------------------------------------------------------ private station location lookup

    /** Explains the Google location processing before requesting foreground location permission. */
    private fun requestStationByGps() {
        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            startStationLocationLookup()
            return
        }

        AlertDialog.Builder(this)
            .setTitle(T("gps_permission_title"))
            .setMessage(T("gps_permission_message"))
            .setPositiveButton(T("gps_continue")) { _, _ ->
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ),
                    gpsPermissionRequestCode
                )
            }
            .setNegativeButton(T("gps_cancel"), null)
            .show()
    }

    /** Prefers Google's fused provider and falls back to Android GPS when Google Play services is unavailable. */
    private fun startStationLocationLookup() {
        stationLocationLookupRequested = true
        stopLocationUpdates()
        bestGpsLocation = null
        Toast.makeText(this, T("gps_searching"), Toast.LENGTH_SHORT).show()

        val availability = try {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this)
        } catch (_: Exception) {
            ConnectionResult.SERVICE_MISSING
        }

        if (availability == ConnectionResult.SUCCESS) {
            startGoogleFusedLookup()
        } else {
            startGpsStationLookup()
        }
    }

    private fun createStationLocationRequest(): LocationRequest =
        LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(1_000L)
            .setMaxUpdateAgeMillis(15_000L)
            .setDurationMillis(60_000L)
            .setWaitForAccurateLocation(true)
            .build()

    /** Checks device location settings so Android/Google can show the standard confirmation dialog if needed. */
    private fun startGoogleFusedLookup() {
        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            stationLocationLookupRequested = false
            Toast.makeText(this, T("gps_permission_denied"), Toast.LENGTH_LONG).show()
            return
        }

        val request = createStationLocationRequest()

        val settingsRequest = LocationSettingsRequest.Builder()
            .addLocationRequest(request)
            .setAlwaysShow(true)
            .build()

        try {
            LocationServices.getSettingsClient(this)
                .checkLocationSettings(settingsRequest)
                .addOnSuccessListener {
                    if (stationLocationLookupRequested && !isFinishing && !isDestroyed) {
                        requestFusedLocationUpdates(request)
                    }
                }
                .addOnFailureListener { error ->
                    if (!stationLocationLookupRequested) return@addOnFailureListener
                    if (error is ResolvableApiException) {
                        try {
                            gpsSettingsResolutionPending = true
                            error.startResolutionForResult(this, gpsSettingsRequestCode)
                        } catch (_: Exception) {
                            gpsSettingsResolutionPending = false
                            startGpsStationLookup()
                        }
                    } else {
                        startGpsStationLookup()
                    }
                }
        } catch (_: SecurityException) {
            startGpsStationLookup()
        } catch (_: Exception) {
            startGpsStationLookup()
        }
    }

    /** Requests fused high-accuracy updates for at most 60 seconds. */
    private fun requestFusedLocationUpdates(request: LocationRequest) {
        stopLocationUpdates()
        bestGpsLocation = null
        val client = LocationServices.getFusedLocationProviderClient(this)
        fusedLocationClient = client

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (!stationLocationLookupRequested || fusedLocationCallback !== this) return
                result.locations.forEach { location ->
                    val previousBest = bestGpsLocation
                    if (location.accuracy > 0f &&
                        (previousBest == null || location.accuracy < previousBest.accuracy)
                    ) {
                        bestGpsLocation = Location(location)
                    }

                    // A very good fix is enough; otherwise keep collecting better estimates.
                    if (location.accuracy > 0f && location.accuracy <= 75f) {
                        val acceptedLocation = Location(location)
                        stationLocationLookupRequested = false
                        stopLocationUpdates()
                        bestGpsLocation = null
                        showNearestStation(acceptedLocation)
                        return
                    }
                }
            }
        }
        fusedLocationCallback = callback

        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnSuccessListener {
                    if (stationLocationLookupRequested &&
                        fusedLocationCallback === callback
                    ) {
                        handler.removeCallbacks(gpsTimeoutRunnable)
                        handler.postDelayed(gpsTimeoutRunnable, 60_000L)
                    }
                }
                .addOnFailureListener {
                    if (stationLocationLookupRequested &&
                        fusedLocationCallback === callback
                    ) {
                        startGpsStationLookup()
                    }
                }
        } catch (_: SecurityException) {
            startGpsStationLookup()
        } catch (_: Exception) {
            startGpsStationLookup()
        }
    }

    /** Native GPS fallback for devices without Google Play services or if fused lookup fails. */
    private fun startGpsStationLookup() {
        if (!stationLocationLookupRequested) return
        stopLocationUpdates()
        val manager = getSystemService(LOCATION_SERVICE) as LocationManager
        if (!manager.allProviders.contains(LocationManager.GPS_PROVIDER)) {
            stationLocationLookupRequested = false
            Toast.makeText(this, T("gps_not_supported"), Toast.LENGTH_LONG).show()
            return
        }
        if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            stationLocationLookupRequested = false
            AlertDialog.Builder(this)
                .setTitle(T("gps_location_disabled_title"))
                .setMessage(T("gps_location_disabled_message"))
                .setPositiveButton(T("gps_open_settings")) { _, _ ->
                    startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
                .setNegativeButton(T("gps_cancel"), null)
                .show()
            return
        }

        gpsLocationManager = manager
        bestGpsLocation = null

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (!stationLocationLookupRequested || gpsLocationListener !== this) return
                val previousBest = bestGpsLocation
                if (location.accuracy > 0f &&
                    (previousBest == null || location.accuracy < previousBest.accuracy)
                ) {
                    bestGpsLocation = Location(location)
                }

                if (location.accuracy > 0f && location.accuracy <= 75f) {
                    val acceptedLocation = Location(location)
                    stationLocationLookupRequested = false
                    stopLocationUpdates()
                    bestGpsLocation = null
                    showNearestStation(acceptedLocation)
                }
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

            override fun onProviderEnabled(provider: String) = Unit

            override fun onProviderDisabled(provider: String) {
                if (!stationLocationLookupRequested || gpsLocationListener !== this) return
                if (provider == LocationManager.GPS_PROVIDER) {
                    stationLocationLookupRequested = false
                    stopLocationUpdates()
                    Toast.makeText(this@MainActivity, T("gps_location_disabled_message"), Toast.LENGTH_LONG).show()
                }
            }
        }
        gpsLocationListener = listener

        try {
            manager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1_000L,
                0f,
                listener
            )
            if (stationLocationLookupRequested) {
                handler.removeCallbacks(gpsTimeoutRunnable)
                handler.postDelayed(gpsTimeoutRunnable, 60_000L)
            }
        } catch (_: SecurityException) {
            stationLocationLookupRequested = false
            stopLocationUpdates()
            Toast.makeText(this, T("gps_permission_denied"), Toast.LENGTH_LONG).show()
        } catch (_: IllegalArgumentException) {
            stationLocationLookupRequested = false
            stopLocationUpdates()
            Toast.makeText(this, T("gps_location_failed"), Toast.LENGTH_LONG).show()
        }
    }

    /** Stops both location providers; no background updates are retained. */
    private fun stopLocationUpdates() {
        handler.removeCallbacks(gpsTimeoutRunnable)

        val fusedClient = fusedLocationClient
        val fusedCallback = fusedLocationCallback
        if (fusedClient != null && fusedCallback != null) {
            fusedClient.removeLocationUpdates(fusedCallback)
        }
        fusedLocationClient = null
        fusedLocationCallback = null

        val manager = gpsLocationManager
        val listener = gpsLocationListener
        if (manager != null && listener != null) {
            try {
                manager.removeUpdates(listener)
            } catch (_: SecurityException) {
                // Permission may have been revoked while the lookup was active.
            }
        }
        gpsLocationManager = null
        gpsLocationListener = null
    }

    /** Evaluates the best location collected during the 60-second lookup. */
    private fun finishStationLocationLookup() {
        if (!stationLocationLookupRequested) return
        stationLocationLookupRequested = false
        val result = bestGpsLocation?.let { Location(it) }
        stopLocationUpdates()
        bestGpsLocation = null
        if (result != null && result.accuracy > 0f && result.accuracy <= 1_500f) {
            showNearestStation(result)
        } else {
            Toast.makeText(this, T("gps_location_failed"), Toast.LENGTH_LONG).show()
        }
    }

    /** Compares the location with the offline station list and applies city/rural radius rules. */
    private fun showNearestStation(location: Location) {
        val suggestion = StationLocationMath.find(location)
        if (suggestion == null) {
            Toast.makeText(this, T("gps_location_failed"), Toast.LENGTH_LONG).show()
            return
        }

        val stationName = StationData.names[suggestion.stationIndex]
        val distanceKm = suggestion.distanceKm
        val allowedRadiusKm = suggestion.allowedRadiusKm
        val distanceText = String.format(Locale.US, "%.1f", distanceKm)
        val radiusText = String.format(Locale.US, "%.0f", allowedRadiusKm)
        val withinRadius = distanceKm <= allowedRadiusKm
        val resultMessage = if (withinRadius) {
            fmt(
                "gps_station_result_message",
                stationNameOnly(stationName),
                distanceText,
                radiusText
            )
        } else {
            fmt(
                "gps_station_outside_message",
                stationNameOnly(stationName),
                distanceText,
                radiusText
            )
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (withinRadius) T("gps_station_result_title") else T("gps_station_outside_title"))
            .setMessage(resultMessage)
        dialog.setPositiveButton(
            if (withinRadius) T("gps_choose_station") else T("gps_choose_anyway")
        ) { _, _ ->
            loadStationForReport(stationName)
            autofillFromHistory()
            handle(Trigger.BAR)
            scheduleRefresh()
        }
        dialog.setNegativeButton(T("gps_cancel"), null)
        dialog.show()
    }

    // ------------------------------------------------ live ("online") calculation

    private fun setupReactiveFields() {
        binding.etHeight.addTextChangedListener(watcher { binding.etHeight.num()?.let { selectedHeight = it }; handle(Trigger.BAR) })
        // latitude is typed as decimal degrees; the pressure formulas get degrees and decimal minutes
        binding.etLatN.addTextChangedListener(watcher {
            binding.etLatN.num()?.let { selectedLatDeg = Math.floor(it); selectedLatMin = (it - selectedLatDeg) * 60.0 }
            handle(Trigger.BAR)
        })
        binding.etBarPress.addTextChangedListener(watcher { handle(Trigger.BAR) })
        binding.etBarTemp.addTextChangedListener(watcher { handle(Trigger.BAR) })
        binding.etPCor.addTextChangedListener(watcher { handle(Trigger.PCOR) })
        binding.etQFE.addTextChangedListener(watcher { handle(Trigger.QFE) })
        binding.etT12.addTextChangedListener(watcher { handle(Trigger.T12) })
        binding.etDry.addTextChangedListener(watcher { handle(Trigger.T) })
        binding.etRH.addTextChangedListener(watcher {
            if (binding.etRH.text.isNullOrBlank()) { if (binding.etWet.num() != null) primaryIsRH = false } else primaryIsRH = true
            handle(Trigger.RH)
        })
        binding.etWet.addTextChangedListener(watcher {
            if (binding.etRH.num() == null) primaryIsRH = false
            handle(Trigger.WT)
        })
        // DP, QFF, 850, QNH, QNH Inches of: editable, but editing them changes nothing else (as in AWSPlus).
    }

    /**
     * Dependency rules (as in AWSPlus):
     *  - Bar Press / Bar Temp  -> P Cor and QFE (then the QFE rules below)
     *  - P Cor typed           -> QFE = Bar Press + P Cor
     *  - QFE, T, RH            -> WT, DP, QFF, 850   (and QNH / QNH Inches of for QFE)
     *  - T12                   -> QFF, 850
     *  - WT typed while RH is the source -> DP only
     * When WT is the source (no RH typed) it takes the role of RH: the other humidity value is calculated.
     */
    private fun handle(trigger: Trigger) {
        val qfe: Double? = when (trigger) {
            Trigger.BAR -> {
                val press = binding.etBarPress.num()
                val barTemp = binding.etBarTemp.num()
                if (press != null && barTemp != null) {
                    try {
                        val (corr, q) = MetCalc.barometerCorrection(press, selectedHeight, selectedLatDeg, selectedLatMin, barTemp)
                        setField(binding.etPCor, corr.f1())
                        setField(binding.etQFE, r1(q).f1())
                    } catch (_: Throwable) {}
                }
                binding.etQFE.num()
            }
            Trigger.PCOR -> {
                val press = binding.etBarPress.num()
                val pcor = binding.etPCor.num()
                if (press != null && pcor != null) setField(binding.etQFE, r1(press + pcor).f1())
                binding.etQFE.num()
            }
            else -> binding.etQFE.num()
        }
        if (qfe == null) return

        val qfeChanged = trigger == Trigger.BAR || trigger == Trigger.PCOR || trigger == Trigger.QFE
        if (qfeChanged) {
            try {
                val (q, qi) = MetCalc.qnhFromQfe(qfe, selectedHeight)
                setField(binding.etQNH, r1(q).f1())
                setField(binding.etQNHInch, qi.f2())
            } catch (_: Throwable) {}
            updateTendency()
        }

        val dry = binding.etDry.num() ?: return
        val wet = binding.etWet.num()
        val rh = binding.etRH.num()
        if (wet == null && rh == null) return
        val t12 = binding.etT12.num() ?: dry
        val useRH = (primaryIsRH && rh != null) || wet == null

        val res = try {
            if (useRH) MetCalc.computeFromRHGivenQFE(qfe, selectedHeight, selectedLatDeg, selectedLatMin, t12, dry, rh!!)
            else MetCalc.computeFromWetBulbGivenQFE(qfe, selectedHeight, selectedLatDeg, selectedLatMin, t12, dry, wet)
        } catch (_: Throwable) { return }

        fun setOther() { if (useRH) setField(binding.etWet, res.wetBulbC.f1()) else setField(binding.etRH, res.relativeHumidity.toString()) }
        fun setDP() = setField(binding.etDP, res.dewPointC.f1())
        fun setQffAnd850() { setField(binding.etQFF, res.qff.f1()); setField(binding.et850, res.h850.f1()) }

        when (trigger) {
            Trigger.T12 -> setQffAnd850()
            Trigger.WT -> {
                if (useRH) {
                    // WT edited while RH is the source: only DP follows.
                    if (wet != null) try {
                        setField(binding.etDP, MetCalc.computeFromWetBulbGivenQFE(qfe, selectedHeight, selectedLatDeg, selectedLatMin, t12, dry, wet).dewPointC.f1())
                    } catch (_: Throwable) {}
                } else { setOther(); setDP(); setQffAnd850() }
            }
            else -> { setOther(); setDP(); setQffAnd850() }
        }
    }

    // ------------------------------------------------- pressure tendency a3 / ppp3

    private fun setupTendency() {
        val w = watcher { updateTendency() }
        binding.etP1.addTextChangedListener(w)
        binding.etP2.addTextChangedListener(w)
        binding.etP3.addTextChangedListener(w)
        // A numeric value typed directly into ppp3 is an explicit observer override.
        // Clearing it restores automatic calculation from the current and earlier QFE values.
        binding.etPpp3.addTextChangedListener(watcher {
            manualTendency = binding.etPpp3.num() != null
            if (!manualTendency) updateTendency()
        })
    }

    private fun updateTendency() {
        // Do not replace an explicitly entered ppp3 value when QFE or the earlier values change.
        if (manualTendency) return
        val now = binding.etQFE.num()
        val p1 = binding.etP1.num()
        val p2 = binding.etP2.num()
        val p3 = binding.etP3.num()
        if (now == null || p3 == null) { setSpinnerValue(binding.spA3, "/"); setField(binding.etPpp3, ""); return }
        val r = PressureTendency.compute(p3, p2, p1, now)
        setSpinnerValue(binding.spA3, r.a.toString())
        setField(binding.etPpp3, r.changeHpa.f1())
    }

    // ---------------------------------------------- time, IR, Ix, hour sections

    private fun irForHour(hour: Int) = when (hour) { 0, 6, 12, 18 -> 1; 3, 9, 15, 21 -> 4; else -> 2 }
    private fun typeNameForHour(hour: Int) = T(when (hour) { 0, 6, 12, 18 -> "type_sm"; 3, 9, 15, 21 -> "type_si"; else -> "type_sn" })

    private fun setupTimeAndReportType() {
        binding.etHour.addTextChangedListener(watcher {
            val h = binding.etHour.int()
            if (h != null && h in 0..23) {
                setSpinnerValue(binding.spIR, irForHour(h).toString())   // automatic; the user may change it afterwards
                binding.tvReportType.text = typeNameForHour(h)
                applyHourSections(h)
            } else {
                binding.tvReportType.text = ""
                applyHourSections(null)
            }
            autofillFromHistory()
            updateMinMxPage()
        })
        binding.etDay.addTextChangedListener(watcher { autofillFromHistory(); updateMinMxPage() })
    }

    private fun applyIxLock() {
        val open = spinnerText(binding.spIX) == "1"
        // Present-weather selectors also feed METAR, even when SYNOP weather
        // group 7 is not reported for this station (IX != 1).
        binding.spWW.isEnabled = true
        binding.spWW2.isEnabled = true
        binding.spWW3.isEnabled = true
        for (s in listOf(binding.spW1, binding.spW2)) {
            s.isEnabled = open
            if (!open) s.setSelection(0)
        }
    }

    private fun show(v: View, visible: Boolean) { v.visibility = if (visible) View.VISIBLE else View.GONE }

    /** Shows only the fields the selected hour needs. */
    private fun applyHourSections(hour: Int?) {
        val h = hour ?: -1
        val sm = h == 0 || h == 6 || h == 12 || h == 18
        show(binding.secSnowGroup, sm)
        show(binding.secETg, h == 6)
        show(binding.secEPrime, sm)
        show(binding.secFreshEvap, sm)
        show(binding.secTminTmax, h == 3 || h == 15)
        show(binding.secSoilT, h == 3 || h == 9 || h == 15)
        show(binding.secSoilM, h == 9)
        show(binding.secSun, h == 18)
        show(binding.secMaxWind, h == 21)
        fun box(f: View) = f.parent as View
        show(box(binding.etEvap), h == 6)                // evaporation: 06 UTC only; E and Tg are also 06 UTC only
        binding.tvSnowTitle.text = keepTogether(
            if (h == 6 || h < 0) T("g_snow")
            else Td("g_snow_sm", "Group 4Esss (E' & Snow Depth) 9SPSPSPSP (Height of Fresh Snow)", "\u06AF\u0631\u0648\u0647 4Esss (E' \u0648 \u0627\u0631\u062A\u0641\u0627\u0639 \u0628\u0631\u0641) 9SPSPSPSP (\u0627\u0631\u062A\u0641\u0627\u0639 \u0628\u0631\u0641 \u062A\u0627\u0632\u0647)"))
        val ir = spinnerText(binding.spIR).toIntOrNull()
        // Group 6 (6RRRTr) is not used when IR=3 or SI (IR=4); SN uses 1-hour rain and SM uses 6-hour rain.
        show(binding.secRainGroup, ir != 3 && ir != 4)
        show(box(binding.etR1h), ir == 2)
        show(box(binding.etR6h), ir == 1 && sm)
        // Group 7R24R24R24R24 is available only at standard SM/SI synoptic hours.
        show(binding.secRain24Group, h >= 0 && h % 3 == 0 && (ir == 1 || ir == 4))
    }

    /**
     * Rotates a refresh icon exactly one full turn clockwise for every click.
     * If clicked again while rotating, the current animation is replaced and a
     * fresh 360-degree turn starts from the icon's visible rotation.
     */
    private fun animateRefreshIcon(icon: View) {
        icon.animate().cancel()
        val startRotation = icon.rotation % 360f
        icon.rotation = startRotation
        icon.animate()
            .rotation(startRotation + 360f)
            .setDuration(550L)
            .setInterpolator(android.view.animation.LinearInterpolator())
            .withEndAction { icon.rotation = 0f }
            .start()
    }

    /**
     * Captures the initial spinner and checkbox values for the Home report form.
     * These are the defaults a user sees when the app is opened for a new report.
     */
    private fun captureHomeFormDefaults() {
        homeDefaultSpinnerSelections.clear()
        homeDefaultCheckStates.clear()

        fun capture(view: View) {
            when (view) {
                is Spinner -> if (view.id != View.NO_ID) {
                    homeDefaultSpinnerSelections[view.id] = view.selectedItemPosition
                }
                is CheckBox -> if (view.id != View.NO_ID) {
                    homeDefaultCheckStates[view.id] = view.isChecked
                }
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) capture(view.getChildAt(i))
            }
        }

        capture(binding.pageHome)
    }

    /**
     * Refreshes the Home report form.
     * A new report receives the current rounded UTC hour; an edited report keeps
     * its stored day/hour and only resets the observation fields. Nothing is saved
     * until the user explicitly presses Save.
     */
    private fun refreshHomeReport() {
        val isEditing = editingReportId != null && editingReportKind == "synop"
        val wasUpdating = isUpdating
        val wasRestoring = isRestoringReport

        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(binding.root.windowToken, 0)
        binding.root.clearFocus()

        isUpdating = true
        isRestoringReport = true
        try {
            fun reset(view: View) {
                when (view) {
                    is EditText -> if (view.id != binding.etDay.id && view.id != binding.etHour.id) {
                        view.setText("")
                    }
                    is Spinner -> homeDefaultSpinnerSelections[view.id]?.let { position ->
                        if (view.adapter != null && position in 0 until view.adapter.count) {
                            view.setSelection(position)
                        }
                    }
                    is CheckBox -> homeDefaultCheckStates[view.id]?.let { view.isChecked = it }
                }
                if (view is ViewGroup) {
                    for (i in 0 until view.childCount) reset(view.getChildAt(i))
                }
            }

            reset(binding.pageHome)

            // Only a new report gets a fresh date/time. An edited report keeps both values.
            if (!isEditing) fillPhoneTime()

            val hour = binding.etHour.int()?.takeIf { it in 0..23 }
            if (hour != null) {
                setSpinnerValue(binding.spIR, irForHour(hour).toString())
                binding.tvReportType.text = typeNameForHour(hour)
            } else {
                binding.tvReportType.text = ""
            }

            visInMeters = spinnerText(binding.spVisUnit) == "m"
            primaryIsRH = false
            manualTendency = false
            onNChanged()
            applyIxLock()
            updateCloudDerived()
            applyHourSections(hour)
        } finally {
            isRestoringReport = wasRestoring
            isUpdating = wasUpdating
        }

        autoFilled.clear()
        preserveSavedCodes = false
        preservedMinMxCode = ""
        currentSynop = ""
        currentMetar = ""

        // Re-run the same hour-based history autofill used when the report time is entered.
        autofillFromHistory()
        refreshCodes()
        binding.pageHome.scrollTo(0, 0)
    }

    /**
     * Refreshes MinMax values against the currently active UTC window.
     * When editing a saved MinMax report, its report day/hour and edit identity
     * remain untouched; only the observation values are reset. Changes remain local
     * until the user saves the edited report.
     */
    private fun refreshMinMaxReport() {
        val isEditing = editingReportId != null && editingReportKind == "minmax"
        val savedDay = binding.etMmDay.text.toString()
        val savedHour = binding.etMmHour.text.toString()
        val wasUpdating = isUpdating
        val wasRestoring = isRestoringReport

        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(binding.root.windowToken, 0)
        binding.root.clearFocus()

        isUpdating = true
        isRestoringReport = true
        try {
            listOf(
                binding.etMmMaxRh, binding.etMmMinRh, binding.etMmMinT,
                binding.etMmMaxFf, binding.etMmMaxDd, binding.etMmMaxT,
                binding.etMmRegionIcao
            ).forEach { it.setText("") }

            // Recalculate the province suggestion rather than retaining an earlier manual override.
            lastAutoMinMaxRegionStation = null
            lastAutoMinMaxRegionCode = null

            if (isEditing) {
                binding.etMmDay.setText(savedDay)
                binding.etMmHour.setText(savedHour)
            }
        } finally {
            isRestoringReport = wasRestoring
            isUpdating = wasUpdating
        }

        autoFilled.clear()
        preserveSavedCodes = false
        preservedMinMxCode = ""
        if (!isEditing) {
            // A normal refresh returns the editable date/time to the current automatic values.
            setField(binding.etMmDay, "")
            setField(binding.etMmHour, "")
            lastAutoMinMaxDay = null
            lastAutoMinMaxHour = null
            minMaxPageWindowKey = null
        }
        updateMinMxPage()

        // updateMinMxPage derives these from the saved window; keep the exact values shown
        // when the user opened the report, even if the device clock has since advanced.
        if (isEditing) {
            binding.etMmDay.setText(savedDay)
            binding.etMmHour.setText(savedHour)
            updateMinMaxRequired(editingMinMaxIsMinimum ?: activeMinMaxPeriod().isMinimum)
            binding.tvMinMxOut.text = minMxCode()
        }
        binding.pageMinMx.scrollTo(0, 0)
    }

    private fun fillPhoneTime() {
        editingReportId = null
        editingReportKind = null
        editingReportYear = null
        editingReportMonth = null
        editingSnapshotVersion = 1
        editingMinMaxIsMinimum = null
        editingMinMaxWindowStartMillis = null
        editingMinMaxWindowEndMillis = null
        preserveSavedCodes = false
        preservedMinMxCode = ""
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        utc.add(Calendar.MINUTE, 30) // report hour = nearest UTC hour (20:30 -> 21:00)
        binding.etDay.setText(utc.get(Calendar.DAY_OF_MONTH).toString())
        binding.etHour.setText(utc.get(Calendar.HOUR_OF_DAY).toString())
    }

    /** Names the hours T12 and the three earlier pressures belong to, and fills them from saved reports. */
    private fun autofillFromHistory() {
        val day = binding.etDay.int()
        val hour = binding.etHour.int()
        if (day == null || hour == null || hour !in 0..23) {
            binding.etT12.hint = boldText(T("hint_temp_utc"))
            for (f in listOf(binding.etP1, binding.etP2, binding.etP3)) f.hint = boldText(T("hint_utc"))
            return
        }
        binding.etT12.hint = boldText(fmt("fmt_temp_utc", history.hourOf(day, hour, 12)))
        binding.etP1.hint = boldText(fmt("fmt_qfe_utc", history.hourOf(day, hour, 1)))
        binding.etP2.hint = boldText(fmt("fmt_qfe_utc", history.hourOf(day, hour, 2)))
        binding.etP3.hint = boldText(fmt("fmt_qfe_utc", history.hourOf(day, hour, 3)))
        if (selectedStationName.isEmpty()) return
        val saved = ReportStore.load(this)
        fun at(back: Int): Report? {
            val c = reportTimeCalendar(day, hour, back)
            return ReportStore.find(saved, selectedStationName, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY))
        }
        // a value that came from a saved report is replaced when the hour changes; a value the user typed is kept
        fun fill(key: String, f: EditText, value: Double?) {
            val cur = f.text.toString()
            if (cur.isBlank() || cur == autoFilled[key]) {
                if (value != null) { setField(f, value.f1()); autoFilled[key] = value.f1() } else { if (cur.isNotBlank()) setField(f, ""); autoFilled.remove(key) }
            }
        }
        fill("t12", binding.etT12, at(12)?.dry)
        handle(Trigger.T12)
        val fields = listOf(binding.etP1, binding.etP2, binding.etP3)
        for (k in 1..3) fill("p$k", fields[k - 1], at(k)?.qfe)
        updateTendency()
    }

    // ------------------------------------------------- N, h, layers, visibility

    private fun setupCloudAndN() {
        // TR is first in the dropdown, but the default total cloud amount remains 0.
        setSpinnerValue(binding.spN, "0")
        setSpinnerValue(binding.spH, "/")
        binding.spN.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (!isRestoringReport) { onNChanged(); scheduleRefresh() }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        for (i in 0 until 4) {
            layerValueSpinners[i].onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    if (!isRestoringReport) { applyLayerEnable(i); updateCloudDerived(); scheduleRefresh() }
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
            layerTypeSpinners[i].onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    if (!isRestoringReport) { updateCloudDerived(); scheduleRefresh() }
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
            layerHeightFields[i].addTextChangedListener(watcher { autoH() })
        }
        onNChanged()
    }

    /** Value choices for cloud layers depend on N; "-" (no entry) comes before TR. */
    private fun layerOptions(n: String): List<String>? {
        val k = n.toIntOrNull()
        return when {
            n == "TR" -> listOf("-", "TR", "0", "1", "/")
            k != null && k in 1..8 -> listOf("-", "TR") + (0..k).map { it.toString() } + listOf("/")
            else -> null // 0, 9 and / : layers are closed
        }
    }

    private fun onNChanged() {
        val n = spinnerText(binding.spN)
        val options = layerOptions(n)
        val open = options != null

        for (i in 0 until 4) {
            val sp = layerValueSpinners[i]
            val previous = spinnerText(sp)
            val list = options ?: listOf("-")
            sp.adapter = StyledArrayAdapter(
                this, list, iconDir = "n",
                followAppDirection = true,
                centerSelected = true
            )
            val keep = list.indexOf(previous)
            val defaultIndex = list.indexOf("-").takeIf { it >= 0 } ?: 0
            sp.setSelection(if (open && keep >= 0) keep else defaultIndex)
            sp.isEnabled = open
            applyLayerEnable(i)
        }

        val vvOpen = n == "9"
        binding.etVertVis.isEnabled = vvOpen
        if (!vvOpen) setField(binding.etVertVis, "")

        when (n) {
            "0" -> { setSpinnerValue(binding.spH, "9"); binding.spH.isEnabled = false }
            "/" -> { setSpinnerValue(binding.spH, "/"); binding.spH.isEnabled = false }
            else -> binding.spH.isEnabled = true
        }
        updateCloudDerived()
    }

    /** Type and Height open as soon as the layer has a Value. */
    private fun applyLayerEnable(i: Int) {
        val v = spinnerText(layerValueSpinners[i])
        val hasValue = layerValueSpinners[i].isEnabled && v != "-" && v.isNotEmpty()
        layerTypeSpinners[i].isEnabled = hasValue
        layerHeightFields[i].isEnabled = hasValue
        if (!hasValue) {
            layerTypeSpinners[i].setSelection(0)
            setField(layerHeightFields[i], "")
        }
    }

    /** h follows the lowest entered layer height unless the observer picks it by hand afterwards. */
    private fun autoH() {
        if (!binding.spH.isEnabled) return
        val lowest = layerHeightFields.mapNotNull { f -> f.int() }.minOrNull() ?: return
        setSpinnerValue(binding.spH, CloudTypes.hCodeForHeight(lowest))
    }

    private fun readCloudLayers(): List<CloudTypes.CloudLayer> = (0 until 4).map { i ->
        CloudTypes.CloudLayer(
            spinnerText(layerValueSpinners[i]),
            spinnerText(layerTypeSpinners[i]),
            layerHeightFields[i].int()
        )
    }

    private var nhItems: List<String> = emptyList()
    private var lastAutoNh = ""

    /**
     * Nh is the amount of low (or, when absent, medium) cloud and cannot
     * exceed total cloud amount N. The selector therefore remains limited to 0..N.
     */
    private fun nhOptions(): List<String> {
        val n = spinnerText(binding.spN)
        val k = n.toIntOrNull()
        val nums = when {
            k != null && k in 1..8 -> (0..k).map { it.toString() }
            n == "TR" -> listOf("0", "1")
            n == "9" || n == "/" -> emptyList()
            else -> listOf("0")
        }
        return nums + listOf("/")
    }

    /** CL, CM and CH are filled by the app. Nh follows the layers by itself until you pick another value from its list. */
    private fun updateCloudDerived() {
        val layers = readCloudLayers()
        val n = spinnerText(binding.spN)
        val d = CloudTypes.derive(layers, n)
        val (cm, ch) = cloudDigits(layers, d)
        binding.tvCL.text = d.cl.toString()
        binding.tvCM.text = cm
        binding.tvCH.text = ch
        val auto = if (n == "9" || n == "/") "/" else d.nh.toString()
        val items = nhOptions()
        if (items != nhItems) {
            nhItems = items
            binding.spNh.adapter = StyledArrayAdapter(this, items, centerSelected = true)
            lastAutoNh = ""
        }
        val current = spinnerText(binding.spNh)
        if (lastAutoNh.isEmpty() || current == lastAutoNh || current !in items) setSpinnerValue(binding.spNh, if (auto in items) auto else items.first())
        lastAutoNh = auto
    }

    private fun setupVisibilityUnit() {
        binding.spVisUnit.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (isRestoringReport) return
                val meters = pos == 1
                if (meters != visInMeters) {
                    val value = binding.etVis.num()
                    visInMeters = meters
                    if (value != null) setField(binding.etVis, if (meters) (value * 1000).roundToInt().toString() else (value / 1000).toString())
                }
                scheduleRefresh()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    // ------------------------------------------------------- live SYNOP / METAR

    /**
     * Builds both codes from whatever is filled in right now. Anything still missing is written as "/"
     * (so 1//// 2//// 3//// 4//// 5//// appear until the values exist). Only a selected station is required.
     */
    private fun refreshCodes() {
        updateInfoCards()
        updateRequired()
        if (preserveSavedCodes) {
            binding.tvSynopOut.text = currentSynop
            binding.tvMetarOut.text = currentMetar
            setQcUnavailable(
                "Saved report is displayed; live QC is not running.",
                "گزارش ذخیره‌شده نمایش داده می‌شود؛ کنترل زنده اجرا نمی‌شود."
            )
            return
        }
        if (selectedStationName.isEmpty()) {
            currentSynop = ""; currentMetar = ""
            binding.tvSynopOut.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            binding.tvSynopOut.layoutDirection = View.LAYOUT_DIRECTION_INHERIT
            binding.tvSynopOut.text = T("msg_select_station")
            binding.tvMetarOut.text = ""
            setQcUnavailable("Select a station to run QC.", "برای اجرای کنترل کیفیت، ایستگاه را انتخاب کنید.")
            return
        }

        val day = binding.etDay.int()
        val hour = binding.etHour.int()?.takeIf { it in 0..23 }
        val synopCode = binding.etSynopCode.text.toString().trim().ifEmpty { "/////" }
        val metarCode = binding.etMetarCode.text.toString().trim().uppercase().ifEmpty { "////" }
        val dry = binding.etDry.num()
        val wet = binding.etWet.num()
        val rh = binding.etRH.num()
        val dewPoint = binding.etDP.num()
        val qfe = binding.etQFE.num()
        val qff = binding.etQFF.num()
        val qnh = binding.etQNH.num()
        val qnhInch = binding.etQNHInch.num()
        val dd = binding.etDd.int()
        val ff = binding.etFf.int()
        val gust = binding.etGust.int()
        val ffExact = binding.etFf.num()        // METAR wind uses the exact m/s (2.7 m/s = 05KT)
        val gustExact = binding.etGust.num()
        val variable = dd == 99 // dd 99 means variable wind (SYNOP 99, METAR VRB)
        val visInput = binding.etVis.num()
        val n = spinnerText(binding.spN)
        val h = spinnerText(binding.spH).ifEmpty { "/" }
        val ix = spinnerText(binding.spIX).toIntOrNull() ?: 2
        val visM = visInput?.let { if (visInMeters) it.roundToInt() else (it * 1000).roundToInt() }
        val hr = hour ?: -1
        val ir = if (hour != null) spinnerText(binding.spIR).toIntOrNull() else null

        val layers = readCloudLayers()
        // SYNOP derivation requires a recognized amount and cloud genus.
        val validLayers = layers.filter { layer ->
            val oktas = CloudTypes.amountToOktas(layer.amount)
            oktas != null && oktas > 0 && CloudTypes.legend.containsKey(layer.typeLabel)
        }
        // METAR also accepts the partial AWOS observations shown in the IRIMO
        // manual: amount-only, height-only, and convective-type-only layers.
        val metarLayers = layers.filter { layer ->
            val amount = CloudTypes.amountToOktas(layer.amount)
            amount != 0 && (
                (amount != null && amount > 0) ||
                    layer.heightM != null ||
                    MetarEncoder.metarCloudSuffix(layer.typeLabel).isNotEmpty()
                )
        }
        val cloud = CloudTypes.derive(layers, n)

        currentSynop = buildSynop(day, hour, hr, ir, synopCode, dry, wet, rh, dewPoint, qfe, qff, dd, ff, variable, visM, n, h, ix, validLayers, cloud)
        currentMetar = buildMetar(day, hour, metarCode, dry, dewPoint, qnh, qnhInch, dd, ffExact, gustExact, variable, visM, n, ix, metarLayers)
        // the codes always read left to right, also in Persian
        for (tv in listOf(binding.tvSynopOut, binding.tvMetarOut)) {
            tv.layoutDirection = View.LAYOUT_DIRECTION_LTR
            tv.textDirection = View.TEXT_DIRECTION_LTR
        }
        binding.tvSynopOut.text = currentSynop
        binding.tvMetarOut.text = currentMetar
        updateQcIndicator(day, hour, dry, dewPoint, rh, qfe, ffExact, gustExact)
    }

    private fun setQcUnavailable(messageEn: String, messageFa: String) {
        currentQcResult = null
        binding.tvQcIndicator.text = "●"
        binding.tvQcIndicator.setTextColor(Color.rgb(135, 145, 155))
        binding.tvQcSummary.text = "QC · " + if (Lang.isFa(this)) messageFa else messageEn
    }

    private fun updateQcIndicator(
        day: Int?,
        hour: Int?,
        airTemperatureC: Double?,
        dewPointC: Double?,
        relativeHumidityPercent: Double?,
        stationPressureHpa: Double?,
        windSpeedMs: Double?,
        windGustMs: Double?
    ) {
        if (selectedStationName.isEmpty() || day == null || hour == null) {
            setQcUnavailable("Enter a valid station and report time.", "ایستگاه و زمان معتبر گزارش را وارد کنید.")
            return
        }

        val currentTime = reportTimeCalendar(day, hour, 0)
        val previousTime = reportTimeCalendar(day, hour, 1)
        val previousReport = ReportStore.find(
            ReportStore.load(this),
            selectedStationName,
            previousTime.get(Calendar.YEAR),
            previousTime.get(Calendar.MONTH) + 1,
            previousTime.get(Calendar.DAY_OF_MONTH),
            previousTime.get(Calendar.HOUR_OF_DAY)
        )
        val previousObservation = previousReport?.let { report ->
            QcObservation(
                airTemperatureC = report.dry,
                dewPointC = parseNumber(report.fields.optString("etDP")),
                relativeHumidityPercent = parseNumber(report.fields.optString("etRH")),
                stationPressureHpa = report.qfe,
                windSpeedMs = parseNumber(report.fields.optString("etFf")),
                windGustMs = parseNumber(report.fields.optString("etGust"))
            )
        }

        val currentObservation = QcObservation(
            airTemperatureC = airTemperatureC,
            dewPointC = dewPointC,
            relativeHumidityPercent = relativeHumidityPercent,
            stationPressureHpa = stationPressureHpa,
            windSpeedMs = windSpeedMs,
            windGustMs = windGustMs
        )
        val result = QcEngine.evaluate(currentObservation, previousObservation)
        currentQcResult = result

        val color = when (result.status) {
            QcStatus.PASS -> Color.rgb(35, 155, 85)
            QcStatus.SUSPECT -> Color.rgb(215, 155, 25)
            QcStatus.ERROR -> Color.rgb(205, 55, 55)
            QcStatus.NO_HISTORY -> Color.rgb(135, 145, 155)
        }
        val firstFinding = result.findings.firstOrNull()
        val message = when (result.status) {
            QcStatus.PASS -> Td("qc_pass", "Checks passed", "کنترل‌ها بدون هشدار")
            QcStatus.SUSPECT -> if (Lang.isFa(this)) firstFinding?.messageFa else firstFinding?.messageEn
            QcStatus.ERROR -> if (Lang.isFa(this)) firstFinding?.messageFa else firstFinding?.messageEn
            QcStatus.NO_HISTORY -> Td("qc_no_history", "No comparable report from the previous UTC hour", "گزارش قابل مقایسه‌ای از ساعت قبل UTC وجود ندارد")
        } ?: Td("qc_review", "Review observation", "مشاهده را بررسی کنید")

        binding.tvQcIndicator.text = "●"
        binding.tvQcIndicator.setTextColor(color)
        binding.tvQcSummary.text = "QC · $message"
        binding.qcStatusRow.contentDescription = Td("qc_title", "Quality control", "کنترل کیفیت") + ". " + message
    }

    private fun showQcDetails() {
        val result = currentQcResult
        val message = when {
            result == null -> Td("qc_unavailable", "QC is not available for this screen.", "کنترل کیفیت برای این صفحه در دسترس نیست.")
            result.findings.isNotEmpty() -> result.findings.joinToString("\\n\\n") {
                if (Lang.isFa(this)) it.messageFa else it.messageEn
            }
            result.status == QcStatus.NO_HISTORY -> Td(
                "qc_no_history_detail",
                "The range and internal checks found no issue in the entered values. The one-hour time-consistency check needs a saved report from the previous UTC hour for this station.",
                "در مقادیر واردشده، ایرادی در کنترل محدوده و سازگاری داخلی پیدا نشد. برای کنترل تغییرات زمانی یک‌ساعته، گزارش ذخیره‌شدهٔ ساعت قبل UTC همین ایستگاه لازم است."
            )
            else -> Td("qc_pass_detail", "No QC issues were detected in the available values.", "در مقادیر موجود، مورد مشکوکی در کنترل کیفیت پیدا نشد.")
        }
        AlertDialog.Builder(this)
            .setTitle(Td("qc_title", "Quality control", "کنترل کیفیت"))
            .setMessage(message)
            .setPositiveButton(Td("ok", "OK", "باشه"), null)
            .show()
    }

    private fun buildSynop(
        day: Int?, hour: Int?, hr: Int, ir: Int?, synopCode: String,
        dry: Double?, wet: Double?, rh: Double?, dewPoint: Double?, qfe: Double?, qff: Double?,
        dd: Int?, ff: Int?, variable: Boolean, visM: Int?, n: String, h: String, ix: Int,
        validLayers: List<CloudTypes.CloudLayer>, cloud: CloudTypes.DerivedCloudGroup
    ): String {
        val header = "AAXX " + (if (day != null && hour != null) SynopEncoder.yygg(day, hour, spinnerText(binding.spIW).toIntOrNull() ?: 1) else "////1")
        val g = mutableListOf<String>()
        g.add(SynopEncoder.iiiii(synopCode))
        val vv = if (visM != null) "%02d".format(SynopEncoder.visibilityCode(visM)) else "//"
        g.add("%s%d%s%s".format(ir?.toString() ?: "/", ix, h, vv))
        g.add(SynopEncoder.groupNddff(n, dd, variable, ff))
        g.add(dry?.let { SynopEncoder.group1_T(it) } ?: "1////")
        g.add(dewPoint?.let { SynopEncoder.group2_Td(it) } ?: "2////")
        g.add(qfe?.let { SynopEncoder.group3_QFE(it) } ?: "3////")
        g.add(qff?.let { SynopEncoder.group4_QFF(it) } ?: "4////")
        g.add(SynopEncoder.groupTendency(spinnerText(binding.spA3).toIntOrNull(), binding.etPpp3.num()))
        if (ir == 1) g.add(SynopEncoder.groupPrecip(binding.etR6h.precip(), 1)) // SM hours: 6 h amount in section 1
        if (ix == 1) {
            val selectedSynopWw = listOf(binding.spWW, binding.spWW2, binding.spWW3)
                .mapNotNull { spinnerText(it).toIntOrNull() }
            val synopWw = SynopEncoder.selectPresentWeatherCode(selectedSynopWw) ?: 0
            g.add(SynopEncoder.group7_weather(
                synopWw,
                spinnerText(binding.spW1),
                spinnerText(binding.spW2)))
        }
        if (validLayers.isNotEmpty()) g.add(cloud8(cloud, validLayers))

        // ---- Section 3
        val s3 = mutableListOf<String>()
        if (hr == 3 || hr == 15) {
            binding.etTmax12.num()?.let { s3.add(SynopEncoder.groupTmax(it)) }
            binding.etTmin12.num()?.let { s3.add(SynopEncoder.groupTmin(it)) }
        }
        if (hr == 6) {
            val tg = binding.etTg.num()
            val e = spinnerText(binding.spE)
            if (tg != null || e != "/") s3.add(SynopEncoder.groupTg(e, tg))
        }
        var snowGroupAdded = false
        if (hr == 0 || hr == 6 || hr == 12 || hr == 18) {
            val ep = spinnerText(binding.spEPrime)
            val sss = spinnerText(binding.spTotalSnow).toIntOrNull()
            if (sss != null || ep != "/") { s3.add(SynopEncoder.groupSnow(ep, sss)); snowGroupAdded = true }
        }
        if (hr == 6) binding.etEvap.num()?.let { s3.add(SynopEncoder.groupEvaporation(it)) }
        if (hr == 18) binding.etSun.num()?.let { s3.add(SynopEncoder.groupSunshine(it)) }
        if (ir == 2) s3.add(SynopEncoder.groupPrecip(binding.etR1h.precip(), 5)) // SN hours: 1 h amount in section 3
        if (hr >= 0 && hr % 3 == 0 && (ir == 1 || ir == 4)) {
            SynopEncoder.group7Precip24(binding.etR24h.precip())?.let { s3.add(it) }
        }
        if (n == "9") {
            binding.etVertVis.int()?.let { s3.add(SynopEncoder.groupVerticalVisibility(it)) }
        } else {
            s3.addAll(cloudLayerGroups(validLayers))
        }
        binding.etGust.int()?.let { s3.add("910%02d".format(it.coerceIn(0, 99))) }
        // fresh snow: only together with the snow group; written with a zero value when none is entered
        if ((hr == 0 || hr == 6 || hr == 12 || hr == 18) && snowGroupAdded) {
            s3.add(SynopEncoder.FRESH_SNOW_TIME_GROUP)
            s3.add(SynopEncoder.groupFreshSnow(parseNumber(spinnerText(binding.spFresh)) ?: 0.0))
        }
        if (s3.isNotEmpty()) { g.add("333"); g.addAll(s3) }

        // ---- Section 5 (wet bulb and humidity are always present, as slashes when unknown)
        g.add("555")
        g.add(wet?.let { SynopEncoder.group1_Tw(it) } ?: "1////")
        g.add(rh?.let { SynopEncoder.group29_RH(it.roundToInt().toLong()) } ?: "29///")
        if (hr == 21) {
            val md = binding.etMaxWindDd.int(); val mf = binding.etMaxWindFf.int()
            val gd = binding.etMaxGustDd.int(); val gf = binding.etMaxGustFf.int()
            if (md != null && mf != null) g.add(SynopEncoder.groupMaxWind(md, mf))
            if (gd != null && gf != null) g.add(SynopEncoder.groupGust24(gd, gf))
        }
        if (hr == 3 || hr == 9 || hr == 15) {
            SynopEncoder.soilTemperatureBlock(listOf(binding.etSoilT5, binding.etSoilT10, binding.etSoilT20, binding.etSoilT30, binding.etSoilT50, binding.etSoilT100).map { it.num() })?.let { g.add(it) }
        }
        if (hr == 9) {
            SynopEncoder.soilMoistureBlock(listOf(binding.etSoilM5, binding.etSoilM10, binding.etSoilM20, binding.etSoilM30, binding.etSoilM50, binding.etSoilM70, binding.etSoilM100).map { it.num() })?.let { g.add(it) }
        }
        return header + "\n" + g.joinToString(" ") + "=\nNNNN"
    }

    /**
     * 8NsChshs groups for section 3: layers from the lowest up; the lowest needs 1/8 or more, the second
     * 3/8 or more, the third 5/8 or more (trace "TR" is below 1/8 and is not reported); Cb is always kept.
     */
    private fun cloudLayerGroups(validLayers: List<CloudTypes.CloudLayer>): List<String> {
        val out = mutableListOf<String>()
        val thresholds = listOf(1, 3, 5)
        var taken = 0
        for (l in validLayers.filter { it.amount != "TR" }.sortedBy { it.heightM ?: Int.MAX_VALUE }) {
            val oktas = CloudTypes.amountToOktas(l.amount) ?: continue
            val genus = CloudTypes.genusDigit(l.typeLabel) ?: continue
            val hm = l.heightM ?: continue
            val isCb = genus == 9
            if (isCb || (taken < thresholds.size && oktas >= thresholds[taken])) {
                out.add(SynopEncoder.groupCloudLayer(oktas, genus, hm))
                if (!isCb) taken++
            }
            if (out.size >= 4) break
        }
        return out
    }

    private fun buildMetar(
        day: Int?, hour: Int?, metarCode: String, dry: Double?, dewPoint: Double?, qnh: Double?, qnhInch: Double?,
        dd: Int?, ff: Double?, gust: Double?, variable: Boolean, visM: Int?, n: String, ix: Int,
        metarLayers: List<CloudTypes.CloudLayer>
    ): String {
        val m = mutableListOf("METAR", metarCode)
        m.add(if (day != null && hour != null) "%02d%02d00Z".format(day, hour) else "//////Z")
        m.add(if ((dd != null || variable) && ff != null) MetarEncoder.windGroup(dd ?: 0, ff, gust, variable) else "/////KT")
        val selectedWw = listOf(binding.spWW, binding.spWW2, binding.spWW3)
            .mapNotNull { spinnerText(it).toIntOrNull() }
        val weatherGroups = MetarWeather.toMetarGroups(selectedWw, visM)
        val unmappedCurrentWeather = selectedWw.any { MetarWeather.hasUnmappedCurrentWeather(it) }
        val skyObscured = n == "9"
        val lowOrConvective = metarLayers.any { layer ->
            cloudLayerPreventsCavok(layer.heightM, layer.typeLabel)
        }
        if (visM != null && visM >= 10000 && !lowOrConvective && weatherGroups.isEmpty() && !unmappedCurrentWeather && !skyObscured) {
            m.add("CAVOK")
        } else {
            m.add(if (visM != null) MetarEncoder.visibilityGroup(visM) else "////")
            m.addAll(weatherGroups)
            when {
                skyObscured -> {
                    m.add(MetarEncoder.verticalVisibilityGroup(binding.etVertVis.int()))
                }
                n == "0" && metarLayers.isEmpty() -> {
                    // A known clear sky is SKC when CAVOK cannot be used.
                    m.add("SKC")
                }
                MetarEncoder.shouldReportNsc(metarLayers) -> {
                    // Clouds at/above 5000 ft with no CB/TCU are not significant.
                    m.add("NSC")
                }
                else -> {
                    for (layer in MetarEncoder.selectCloudLayers(metarLayers)) {
                        m.add(MetarEncoder.cloudLayerGroup(layer))
                    }
                }
            }
        }
        fun t(x: Double?): String = if (x == null) "//" else (Math.round(x).toInt()).let { (if (it < 0) "M" else "") + "%02d".format(
            abs(it)
        ) }
        m.add(t(dry) + "/" + t(dewPoint))
        m.add(if (qnh != null) MetarEncoder.qnhGroup(qnh) else "Q////")
        if (binding.cbIncludeQnhInch.isChecked && qnhInch != null) m.add(MetarEncoder.qnhInchGroup(qnhInch))
        return m.joinToString(" ") + "=\nNNNN"
    }
}

/** Returns whether a layer disqualifies CAVOK under the IRIMO 5000-ft threshold. */
internal fun cloudLayerPreventsCavok(heightM: Int?, typeLabel: String): Boolean {
    val type = typeLabel.trim()
    return heightM == null ||
        heightM < MetarEncoder.MIN_CLOUD_BASE_METRES ||
        MetarEncoder.metarCloudSuffix(type).isNotEmpty() ||
        type.isEmpty() || type == "-" || type == "/"
}
