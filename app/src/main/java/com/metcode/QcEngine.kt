package com.metcode

import java.util.Locale
import kotlin.math.abs

enum class QcSeverity { ERROR, SUSPECT }

enum class QcStatus { PASS, SUSPECT, ERROR, NO_HISTORY }

data class QcObservation(
    val airTemperatureC: Double?,
    val dewPointC: Double?,
    val relativeHumidityPercent: Double?,
    val stationPressureHpa: Double?,
    val windSpeedMs: Double?,
    val windGustMs: Double?
)

data class QcFinding(
    val severity: QcSeverity,
    val summaryEn: String,
    val summaryFa: String,
    val messageEn: String,
    val messageFa: String
)

data class QcResult(
    val status: QcStatus,
    val findings: List<QcFinding>,
    val temporalComparisonAvailable: Boolean
)

/**
 * On-device quality screening for the values entered in MetCode.
 *
 * References:
 * - WMO-No. 488, Guide to the Global Observing System, Part VI:
 *   broad plausible ranges for automatic weather-station observations.
 * - WMO-No. 305 (1993), Chapter VI, section VI.21:
 *   suggested sub-daily time-consistency tolerances for 1-hour intervals:
 *   air temperature 4 °C, dew point 4 °C, pressure 3 hPa.
 *
 * The time test is deliberately limited to an exact previous-hour report.
 * A flag means "review", not "reject": real meteorological changes can exceed
 * a threshold. No observation is modified by this class.
 */
object QcEngine {

    private const val AIR_TEMPERATURE_MIN = -90.0
    private const val AIR_TEMPERATURE_MAX = 70.0
    private const val DEW_POINT_MIN = -80.0
    private const val DEW_POINT_MAX = 50.0
    private const val RELATIVE_HUMIDITY_MIN = 0.0
    private const val RELATIVE_HUMIDITY_MAX = 100.0
    private const val PRESSURE_MIN = 500.0
    private const val PRESSURE_MAX = 1100.0
    private const val WIND_SPEED_MIN = 0.0
    private const val WIND_SPEED_MAX = 75.0
    private const val WIND_GUST_MIN = 0.0
    private const val WIND_GUST_MAX = 150.0

    private const val HOURLY_AIR_TEMPERATURE_LIMIT_C = 4.0
    private const val HOURLY_DEW_POINT_LIMIT_C = 4.0
    private const val HOURLY_PRESSURE_LIMIT_HPA = 3.0

    fun evaluate(current: QcObservation, previousHour: QcObservation?): QcResult {
        val findings = mutableListOf<QcFinding>()

        checkRange(
            findings, current.airTemperatureC,
            AIR_TEMPERATURE_MIN, AIR_TEMPERATURE_MAX,
            "Air temperature", "دمای هوا"
        )
        checkRange(
            findings, current.dewPointC,
            DEW_POINT_MIN, DEW_POINT_MAX,
            "Dew point", "نقطه شبنم"
        )
        checkRange(
            findings, current.relativeHumidityPercent,
            RELATIVE_HUMIDITY_MIN, RELATIVE_HUMIDITY_MAX,
            "Relative humidity", "رطوبت نسبی"
        )
        checkRange(
            findings, current.stationPressureHpa,
            PRESSURE_MIN, PRESSURE_MAX,
            "Station pressure", "فشار ایستگاه"
        )
        checkRange(
            findings, current.windSpeedMs,
            WIND_SPEED_MIN, WIND_SPEED_MAX,
            "Wind speed", "سرعت باد"
        )
        checkRange(
            findings, current.windGustMs,
            WIND_GUST_MIN, WIND_GUST_MAX,
            "Wind gust", "تندباد"
        )

        val airTemperature = current.airTemperatureC
        val dewPoint = current.dewPointC
        if (airTemperature != null && dewPoint != null && dewPoint > airTemperature) {
            findings += QcFinding(
                QcSeverity.ERROR,
                "Dew point exceeds air temperature.",
                "نقطه شبنم بالاتر از دمای هواست.",
                "Dew point is higher than air temperature.",
                "دمای نقطه شبنم از دمای هوا بیشتر است."
            )
        }

        val windSpeed = current.windSpeedMs
        val windGust = current.windGustMs
        if (windSpeed != null && windGust != null && windGust < windSpeed) {
            findings += QcFinding(
                QcSeverity.ERROR,
                "Wind gust is below wind speed.",
                "تندباد از سرعت باد کمتر است.",
                "Wind gust is lower than wind speed.",
                "سرعت تندباد از سرعت باد کمتر است."
            )
        }

        if (previousHour != null) {
            checkTimeDifference(
                findings,
                "Air temperature", "دمای هوا",
                current.airTemperatureC, previousHour.airTemperatureC,
                HOURLY_AIR_TEMPERATURE_LIMIT_C, "°C", 1
            )
            checkTimeDifference(
                findings,
                "Dew point", "نقطه شبنم",
                current.dewPointC, previousHour.dewPointC,
                HOURLY_DEW_POINT_LIMIT_C, "°C", 1
            )
            checkTimeDifference(
                findings,
                "Station pressure", "فشار ایستگاه",
                current.stationPressureHpa, previousHour.stationPressureHpa,
                HOURLY_PRESSURE_LIMIT_HPA, "hPa", 1
            )
        }

        val temporalComparisonAvailable = previousHour != null && (
            (current.airTemperatureC != null && previousHour.airTemperatureC != null) ||
                (current.dewPointC != null && previousHour.dewPointC != null) ||
                (current.stationPressureHpa != null && previousHour.stationPressureHpa != null)
            )
        val status = when {
            findings.any { it.severity == QcSeverity.ERROR } -> QcStatus.ERROR
            findings.any { it.severity == QcSeverity.SUSPECT } -> QcStatus.SUSPECT
            !temporalComparisonAvailable -> QcStatus.NO_HISTORY
            else -> QcStatus.PASS
        }

        return QcResult(status, findings, temporalComparisonAvailable)
    }

    private fun checkRange(
        findings: MutableList<QcFinding>,
        value: Double?,
        minimum: Double,
        maximum: Double,
        labelEn: String,
        labelFa: String
    ) {
        if (value == null || value in minimum..maximum) return
        val shown = format(value)
        val range = "${format(minimum)} to ${format(maximum)}"
        findings += QcFinding(
            QcSeverity.ERROR,
            "$labelEn outside range ($shown).",
            "$labelFa خارج از محدوده ($shown).",
            "$labelEn ($shown) is outside the broad QC range ($range).",
            "$labelFa ($shown) خارج از محدوده عمومی کنترل کیفیت ($range) است."
        )
    }

    private fun checkTimeDifference(
        findings: MutableList<QcFinding>,
        labelEn: String,
        labelFa: String,
        current: Double?,
        previous: Double?,
        limit: Double,
        unit: String,
        intervalHours: Int
    ) {
        if (current == null || previous == null) return
        val difference = abs(current - previous)
        if (difference <= limit) return

        val delta = format(difference)
        val threshold = format(limit)
        findings += QcFinding(
            QcSeverity.SUSPECT,
            "$labelEn changed by $delta $unit.",
            "تغییر $labelFa: $delta $unit.",
            "$labelEn changed by $delta $unit in $intervalHours hour(s) (WMO screening limit: $threshold $unit). Review both reports.",
            "تغییر $labelFa برابر $delta $unit در $intervalHours ساعت است (حد بررسی WMO: $threshold $unit). هر دو گزارش را بررسی کنید."
        )
    }

    private fun format(value: Double): String =
        String.format(Locale.US, "%.1f", value).removeSuffix(".0")
}
