package com.metcode

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * METAR (FM-15) group encoders, validated against the worked example in
 * the station's METAR manual (wind/visibility/cloud/temp-dewpoint/QNH all
 * matched exactly). Present/past weather phenomena are pass-through --
 * the observer selects them from a list, this does not infer them.
 */
object MetarEncoder {

    /**
     * speedMs/gustMs are in m/s and may have decimals (2.7 m/s = 5.25 kt = "05KT"). METAR wind is reported in knots -- verified against a real
     * station example: 2 m/s -> "04KT". Converts and rounds here so callers
     * never pass raw m/s into the code string by mistake.
     */
    fun windGroup(dirDeg: Int, speedMs: Double, gustMs: Double?, variable: Boolean = false): String {
        val speedKt = (speedMs * 1.943844).roundToInt()
        val gustKt = gustMs?.let { (it * 1.943844).roundToInt() }
        val dirStr = if (variable) "VRB" else "%03d".format(dirDeg)
        val g = if (gustKt != null && gustKt > speedKt) "G%02d".format(gustKt) else ""
        return "$dirStr%02dKT$g".format(speedKt)
    }

    fun visibilityGroup(visM: Int): String {
        if (visM >= 10000) return "9999"
        val v = when {
            visM < 800 -> (visM / 50) * 50
            visM < 5000 -> (visM / 100) * 100
            else -> (visM / 1000) * 1000
        }
        return "%04d".format(v)
    }

    fun cloudAmountCode(octas: Int): String = when {
        octas <= 0 -> "SKC"
        octas <= 2 -> "FEW"
        octas <= 4 -> "SCT"
        octas <= 7 -> "BKN"
        else -> "OVC"
    }

    /**
     * Selects the cloud layers that belong in an FM-15 METAR cloud report.
     *
     * WMO-No. 306, FM 15, Regulation 15.9.1.4:
     *  - first group: lowest individual layer, regardless of amount;
     *  - second group: next higher layer covering more than 2 oktas;
     *  - third group: next higher layer covering more than 4 oktas;
     *  - additionally: every observed significant convective layer (CB/TCU)
     *    not already selected by one of the three main criteria.
     *
     * The returned groups are ordered from the lowest to the highest base.
     * This affects METAR only; SYNOP cloud groups and CL/CM/CH/Nh are unchanged.
     */
    fun selectCloudLayers(layers: List<CloudTypes.CloudLayer>): List<CloudTypes.CloudLayer> {
        val ordered = layers.withIndex()
            .sortedBy { it.value.heightM ?: Int.MAX_VALUE }

        if (ordered.isEmpty()) return emptyList()

        fun oktas(indexed: IndexedValue<CloudTypes.CloudLayer>): Int =
            CloudTypes.amountToOktas(indexed.value.amount) ?: 0

        // "TR" has no direct METAR amount code. It must not occupy one of the
        // three ordinary cloud-layer slots, but CB/TCU at trace amount remains
        // reportable as a significant convective cloud.
        val ordinaryLayers = ordered.filter { it.value.amount != "TR" }
        val selectedOriginalIndexes = mutableSetOf<Int>()

        if (ordinaryLayers.isNotEmpty()) {
            // First ordinary group: lowest layer, regardless of amount.
            selectedOriginalIndexes += ordinaryLayers.first().index

            // Second ordinary group: next higher layer with more than 2 oktas.
            val secondPosition = ordinaryLayers.indices.firstOrNull { position ->
                position > 0 && oktas(ordinaryLayers[position]) > 2
            } ?: -1
            val second = ordinaryLayers.getOrNull(secondPosition)
            if (second != null) selectedOriginalIndexes += second.index

            // Third ordinary group: next higher layer with more than 4 oktas.
            val thirdSearch = if (secondPosition >= 0) {
                ordinaryLayers.drop(secondPosition + 1)
            } else {
                ordinaryLayers.drop(1)
            }
            val third = thirdSearch.firstOrNull { oktas(it) > 4 }
            if (third != null) selectedOriginalIndexes += third.index
        }

        // CB and TCU are reported in addition to the three ordinary groups,
        // whether or not their amount met the normal layer-selection criteria.
        ordered.forEach { indexed ->
            if (metarCloudSuffix(indexed.value.typeLabel, indexed.value.toweringCumulus).isNotEmpty()) {
                selectedOriginalIndexes += indexed.index
            }
        }

        return ordered.filter { it.index in selectedOriginalIndexes }.map { it.value }
    }

    /**
     * Cloud group, height in feet. METAR only ever writes a type suffix for
     * CB (cumulonimbus) or TCU (towering cumulus) -- every other cloud type
     * (plain CU, SC, ST, AS, AC, CI, etc.) gets no suffix at all. Confirmed
     * against a real station example: CU1 -> "FEW035" with no suffix.
     * Pass metarCloudSuffix(synopCloudTypeLabel) for cloudType.
     */
    fun cloudHeightGroup(amountCode: String, heightFt: Int, cloudType: String = ""): String {
        val h = if (heightFt <= 10000) heightFt / 100 else (heightFt / 1000) * 10
        return "%s%03d%s".format(amountCode, h, cloudType)
    }

    /**
     * Cloud group with the base height in metres.
     * ICAO Annex 3 uses 30 m steps up to 3000 m (10000 ft); values are
     * rounded down. Above 10000 ft, use 1000-ft steps, also rounded down.
     * A missing base is ///, never 000 (which means below 30 m).
     */
    fun cloudHeightGroupMeters(amountCode: String, heightM: Int?, cloudType: String = ""): String {
        val heightCode = when {
            heightM == null || heightM < 0 -> "///"
            heightM <= 3000 -> "%03d".format((heightM / 30).coerceAtMost(100))
            else -> {
                val heightFt = heightM.toLong() * 10_000L / 3048L
                val thousandsOfFeet = (heightFt / 1000L).toInt().coerceAtLeast(10)
                "%03d".format(thousandsOfFeet * 10)
            }
        }
        return "$amountCode$heightCode$cloudType"
    }

    /**
     * Maps the entered SYNOP cloud genus and the observer's separate TCU flag
     * to the METAR suffix. WMO CL=2 does not distinguish mediocris from
     * congestus, so CU2 alone must not be encoded as TCU.
     */
    fun metarCloudSuffix(synopCloudTypeLabel: String, toweringCumulus: Boolean = false): String {
        val label = synopCloudTypeLabel.uppercase()
        return when {
            label.startsWith("CB") -> "CB"
            // WMO CL=2 includes both Cumulus mediocris and congestus;
            // require an explicit observer selection for a TCU suffix.
            toweringCumulus || label.contains("TCU") -> "TCU"
            else -> ""
        }
    }

    fun tempDewpointGroup(tC: Int, tdC: Int): String {
        fun fmt(x: Int): String {
            val sign = if (x < 0) "M" else ""
            return "$sign%02d".format(abs(x))
        }
        return "${fmt(tC)}/${fmt(tdC)}"
    }

    /** QNH group: truncates (does not round) the decimal part, per the manual. */
    fun qnhGroup(qnhHpa: Double): String {
        val value = qnhHpa.toInt() // truncation toward zero, matching the manual's rule
        return "Q%04d".format(value)
    }

    /**
     * QNH-in-inches group: "A" + inHg*100, truncated to 4 digits. Optional --
     * only appended when the observer's checkbox for it is on. Confirmed
     * against a real station example: 30.14 inHg -> "A3014".
     */
    fun qnhInchGroup(qnhInHg: Double): String {
        val value = (qnhInHg * 100).toInt() // truncation, matching qnhGroup's convention
        return "A%04d".format(value)
    }

    /** CAVOK applies when visibility >=10km, no cloud below 5000ft/minimum sector altitude, no significant weather. */
    fun isCavok(visM: Int, lowestCloudFt: Int?, significantWeather: Boolean): Boolean {
        return visM >= 10000 && (lowestCloudFt == null || lowestCloudFt >= 5000) && !significantWeather
    }

    /** Vertical visibility group, e.g. VV002 (hundreds of feet). */
    fun verticalVisibilityGroup(vvM: Int): String = "VV%03d".format(vvM / 30)
}
