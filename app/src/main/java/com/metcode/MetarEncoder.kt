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
     * Selects METAR layers according to the IRIMO rules: the lowest layer,
     * the next higher layer with more than 2 oktas, and the next higher layer
     * with more than 4 oktas. Significant CB/TCU not otherwise selected are
     * added. Collocated CB and TCU are first combined and reported as CB.
     */
    fun selectCloudLayers(layers: List<CloudTypes.CloudLayer>): List<CloudTypes.CloudLayer> {
        val mergedLayers = mergeCollocatedCbTcuLayers(layers)
        val ordered = mergedLayers.withIndex()
            .sortedBy { it.value.heightM ?: Int.MAX_VALUE }

        if (ordered.isEmpty()) return emptyList()

        fun oktas(indexed: IndexedValue<CloudTypes.CloudLayer>): Int =
            CloudTypes.amountToOktas(indexed.value.amount) ?: 0

        // Trace and zero-amount entries do not occupy ordinary layer slots.
        // An unknown amount may still be the lowest reported layer.
        val ordinaryLayers = ordered.filter { it.value.amount != "TR" && it.value.amount != "0" }
        val selectedOriginalIndexes = mutableSetOf<Int>()

        if (ordinaryLayers.isNotEmpty()) {
            selectedOriginalIndexes += ordinaryLayers.first().index

            val secondPosition = ordinaryLayers.indices.firstOrNull { position ->
                position > 0 && oktas(ordinaryLayers[position]) > 2
            } ?: -1
            val second = ordinaryLayers.getOrNull(secondPosition)
            if (second != null) selectedOriginalIndexes += second.index

            val thirdSearch = if (secondPosition >= 0) {
                ordinaryLayers.drop(secondPosition + 1)
            } else {
                ordinaryLayers.drop(1)
            }
            val third = thirdSearch.firstOrNull { oktas(it) > 4 }
            if (third != null) selectedOriginalIndexes += third.index
        }

        ordered.forEach { indexed ->
            if (metarCloudSuffix(indexed.value.typeLabel).isNotEmpty()) {
                selectedOriginalIndexes += indexed.index
            }
        }

        return ordered.filter { it.index in selectedOriginalIndexes }.map { it.value }
    }

    /**
     * IRIMO 3.3.8: if CB and TCU bases coincide, their amounts are combined
     * and only CB is retained as the reported type. If either amount is
     * unknown, the combined amount is reported as unknown.
     */
    private fun mergeCollocatedCbTcuLayers(
        layers: List<CloudTypes.CloudLayer>
    ): List<CloudTypes.CloudLayer> {
        val consumed = mutableSetOf<Int>()
        val result = mutableListOf<CloudTypes.CloudLayer>()

        for (index in layers.indices) {
            if (index in consumed) continue
            val layer = layers[index]
            val height = layer.heightM
            val suffix = metarCloudSuffix(layer.typeLabel)

            if (height != null && (suffix == "CB" || suffix == "TCU")) {
                val collocated = layers.withIndex().filter { indexed ->
                    indexed.index !in consumed &&
                        indexed.value.heightM == height &&
                        metarCloudSuffix(indexed.value.typeLabel) in setOf("CB", "TCU")
                }
                val hasCb = collocated.any { metarCloudSuffix(it.value.typeLabel) == "CB" }
                val hasTcu = collocated.any { metarCloudSuffix(it.value.typeLabel) == "TCU" }

                if (hasCb && hasTcu) {
                    consumed += collocated.map { it.index }
                    val amounts = collocated.map { CloudTypes.amountToOktas(it.value.amount) }
                    val combinedAmount = if (amounts.all { it != null }) {
                        amounts.filterNotNull().sum().coerceAtMost(8).toString()
                    } else {
                        "/"
                    }
                    val cbLayer = collocated.first { metarCloudSuffix(it.value.typeLabel) == "CB" }.value
                    result += CloudTypes.CloudLayer(combinedAmount, cbLayer.typeLabel, height)
                    continue
                }
            }

            consumed += index
            result += layer
        }

        return result
    }

    /**
     * Encodes a METAR cloud layer, including IRIMO AWOS partial-detection
     * examples: amount-only BKN///, height-only ///015, and convective-type-
     * only ///CB. A missing cloud type is not inferred.
     */
    fun cloudLayerGroup(layer: CloudTypes.CloudLayer): String {
        val oktas = CloudTypes.amountToOktas(layer.amount)?.takeIf { it > 0 }
        val amountCode = oktas?.let(::cloudAmountCode) ?: "///"
        val suffix = metarCloudSuffix(layer.typeLabel)
        if (amountCode == "///" && layer.heightM == null && suffix.isNotEmpty()) {
            return "///$suffix"
        }
        val unknownTypeSuffix = if (
            layer.typeLabel.trim() == "/" && oktas != null && layer.heightM != null
        ) "///" else ""
        return cloudHeightGroupMeters(amountCode, layer.heightM, suffix + unknownTypeSuffix)
    }

    /**
     * NSC applies only when every cloud base is known and at or above 5000 ft
     * (1524 m), no CB/TCU is present, and the sky is not obscured.
     */
    fun shouldReportNsc(layers: List<CloudTypes.CloudLayer>): Boolean {
        if (layers.isEmpty()) return false
        return layers.all { layer ->
            val type = layer.typeLabel.trim()
            layer.heightM != null &&
                layer.heightM >= MIN_CLOUD_BASE_METRES &&
                type.isNotEmpty() && type != "-" && type != "/" &&
                metarCloudSuffix(type).isEmpty()
        }
    }

    const val MIN_CLOUD_BASE_METRES = 1524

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
     * Cloud base height supplied in metres by the app UI, encoded according
     * to IRIMO 7.2.8. Heights through 3000 m use 30 m steps; heights above
     * 3000 m use 300 m steps. Values are always rounded down.
     */
    fun cloudHeightGroupMeters(amountCode: String, heightM: Int?, cloudType: String = ""): String {
        val heightCode = when {
            heightM == null || heightM < 0 -> "///"
            heightM <= 3000 -> "%03d".format((heightM / 30).coerceAtMost(100))
            else -> "%03d".format((heightM / 300) * 10)
        }
        return "$amountCode$heightCode$cloudType"
    }

    /**
     * Maps SYNOP cloud type labels to METAR convective suffixes. CU2 is
     * reported as TCU; CB3 and CB9 are reported as CB.
     */
    fun metarCloudSuffix(synopCloudTypeLabel: String): String {
        val label = synopCloudTypeLabel.uppercase()
        return when {
            label == "CU2" -> "TCU"
            label.startsWith("CB") -> "CB"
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

    /** Vertical visibility in metres; an unobserved value is reported as VV///. */
    fun verticalVisibilityGroup(vvM: Int?): String =
        if (vvM == null || vvM < 0) "VV///" else "VV%03d".format((vvM / 30).coerceAtMost(999))
}
