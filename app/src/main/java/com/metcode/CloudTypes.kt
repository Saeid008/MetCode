package com.metcode

enum class CloudCategory { CL, CM, CH }

data class CloudTypeInfo(val category: CloudCategory, val codeFigure: Int)

/**
 * Legend for the cloud_types dropdown, matching AWSPlus's own labels.
 * CL = Table 0513, CM = Table 0515, CH = Table 0509.
 */
object CloudTypes {
    val legend: Map<String, CloudTypeInfo> = mapOf(
        "CU1" to CloudTypeInfo(CloudCategory.CL, 1),
        "CU2" to CloudTypeInfo(CloudCategory.CL, 2),
        "CB3" to CloudTypeInfo(CloudCategory.CL, 3),
        "SC4" to CloudTypeInfo(CloudCategory.CL, 4),
        "SC5" to CloudTypeInfo(CloudCategory.CL, 5),
        "ST6" to CloudTypeInfo(CloudCategory.CL, 6),
        "FS,FC7" to CloudTypeInfo(CloudCategory.CL, 7),
        "CU,SC8" to CloudTypeInfo(CloudCategory.CL, 8),
        "CB9" to CloudTypeInfo(CloudCategory.CL, 9),

        "AS1" to CloudTypeInfo(CloudCategory.CM, 1),
        "AS2" to CloudTypeInfo(CloudCategory.CM, 2),
        "NS2" to CloudTypeInfo(CloudCategory.CM, 2),
        "AC3" to CloudTypeInfo(CloudCategory.CM, 3),
        "AC4" to CloudTypeInfo(CloudCategory.CM, 4),
        "AC5" to CloudTypeInfo(CloudCategory.CM, 5),
        "AC6" to CloudTypeInfo(CloudCategory.CM, 6),
        "AC7" to CloudTypeInfo(CloudCategory.CM, 7),
        "AC,AS7" to CloudTypeInfo(CloudCategory.CM, 7),
        "AC8" to CloudTypeInfo(CloudCategory.CM, 8),
        "AC9" to CloudTypeInfo(CloudCategory.CM, 9),

        "CI1" to CloudTypeInfo(CloudCategory.CH, 1),
        "CI2" to CloudTypeInfo(CloudCategory.CH, 2),
        "CI3" to CloudTypeInfo(CloudCategory.CH, 3),
        "CI4" to CloudTypeInfo(CloudCategory.CH, 4),
        "CS5" to CloudTypeInfo(CloudCategory.CH, 5),
        "CS6" to CloudTypeInfo(CloudCategory.CH, 6),
        "CS7" to CloudTypeInfo(CloudCategory.CH, 7),
        "CS8" to CloudTypeInfo(CloudCategory.CH, 8),
        "CC9" to CloudTypeInfo(CloudCategory.CH, 9)
    )

    /** "TR" or "-"/"/" -> special; otherwise 0-8 oktas. */
    fun amountToOktas(value: String): Int? = when (value) {
        "TR" -> 1 // WMO convention: trace cloud still reports Nh=1, not 0
        "-", "/" -> null
        else -> value.toIntOrNull()
    }

    data class CloudLayer(val amount: String, val typeLabel: String, val heightM: Int?)

    data class DerivedCloudGroup(val nh: Int, val cl: Int, val cm: Int, val ch: Int)

    /**
     * Derives Nh/CL/CM/CH from the entered layers.
     *
     * Nh selection follows the app's observing rule:
     *  - use CL when any low cloud is present; otherwise use CM;
     *  - CH alone gives Nh=0;
     *  - for layers in the selected category, add amounts whose bases are
     *    at the same entered height; when base heights differ, take the
     *    height-group with the greatest total amount;
     *  - cap the result at 8 oktas and, when N is supplied, at total cloud amount N.
     *
     * Layers with no height are compared individually because their base
     * level cannot safely be assumed to match another layer.
     *
     * CL/CM/CH are selected using the WMO International Cloud Atlas
     * priority instructions; amount is considered only for CL fallback
     * cases where the Atlas explicitly requires predominance.
     */
    fun derive(layers: List<CloudLayer>, totalCloudAmount: String? = null): DerivedCloudGroup {
        val classified = layers.mapNotNull { layer ->
            val oktas = amountToOktas(layer.amount)?.coerceIn(0, 8) ?: return@mapNotNull null
            if (oktas <= 0) return@mapNotNull null
            val info = legend[layer.typeLabel] ?: return@mapNotNull null
            Triple(layer, oktas, info)
        }

        // CL/CM/CH are selected by the WMO International Cloud Atlas
        // priority rules, not by the largest individual cloud amount.
        // Amount is used only where WMO explicitly requires predominance.
        fun selectCode(category: CloudCategory): Int {
            val categoryLayers = classified.filter { it.third.category == category }
            if (categoryLayers.isEmpty()) return 0

            val labels = categoryLayers.map { it.first.typeLabel.trim().uppercase() }.toSet()
            val amountsByCode = categoryLayers.groupBy { it.third.codeFigure }
                .mapValues { (_, entries) -> entries.sumOf { it.second } }

            return when (category) {
                CloudCategory.CL -> {
                    // WMO 2.8.3.1: highest-priority applicable condition first.
                    when {
                        "CB9" in labels -> 9
                        "CB3" in labels -> 3
                        "SC4" in labels -> 4
                        "CU,SC8" in labels -> 8
                        "CU2" in labels -> 2
                        else -> {
                            // Only the remaining CL cases are selected by predominance.
                            listOf(7, 6, 5, 1)
                                .filter { it in amountsByCode }
                                .maxWithOrNull(
                                    compareBy<Int> { amountsByCode[it] ?: 0 }
                                        .thenBy { listOf(7, 6, 5, 1).indexOf(it) * -1 }
                                ) ?: 0
                        }
                    }
                }
                CloudCategory.CM -> {
                    // WMO 2.8.3.2: AC coexisting with AS or NS is CM=7,
                    // even if the individual AC selection was another code.
                    val hasAltocumulus = categoryLayers.any {
                        it.first.typeLabel.trim().uppercase().startsWith("AC")
                    }
                    val hasAltostratusOrNimbostratus = categoryLayers.any {
                        val label = it.first.typeLabel.trim().uppercase()
                        label.startsWith("AS") || label.startsWith("NS")
                    }
                    when {
                        "AC9" in labels -> 9
                        "AC8" in labels -> 8
                        hasAltocumulus && hasAltostratusOrNimbostratus -> 7
                        else -> listOf(6, 5, 4, 7, 3, 1, 2)
                            .firstOrNull { code -> categoryLayers.any { it.third.codeFigure == code } }
                            ?: 0
                    }
                }
                CloudCategory.CH -> {
                    // WMO 2.8.3.3 priority sequence.
                    listOf(9, 7, 8, 6, 5, 4, 3, 2, 1)
                        .firstOrNull { code -> categoryLayers.any { it.third.codeFigure == code } }
                        ?: 0
                }
            }
        }

        val nhCategory = when {
            classified.any { it.third.category == CloudCategory.CL } -> CloudCategory.CL
            classified.any { it.third.category == CloudCategory.CM } -> CloudCategory.CM
            else -> null // high clouds alone never determine Nh
        }

        val nhLayers = if (nhCategory == null) emptyList() else classified.filter { it.third.category == nhCategory }
        val sameHeightTotals = nhLayers
            .filter { it.first.heightM != null }
            .groupBy { it.first.heightM!! }
            .values
            .map { group -> group.sumOf { it.second }.coerceAtMost(8) }
        val unknownHeightAmounts = nhLayers
            .filter { it.first.heightM == null }
            .map { it.second.coerceAtMost(8) }
        val calculatedNh = (sameHeightTotals + unknownHeightAmounts).maxOrNull() ?: 0
        // WMO group 8 uses Nh as a subset of total cloud amount N; never let Nh exceed N.
        val nLimit = when (totalCloudAmount?.trim()) {
            "TR" -> 1
            else -> totalCloudAmount?.trim()?.toIntOrNull()?.takeIf { it in 0..8 }
        }
        val nh = if (nLimit == null) calculatedNh else calculatedNh.coerceAtMost(nLimit)

        return DerivedCloudGroup(
            nh = nh,
            cl = selectCode(CloudCategory.CL),
            cm = selectCode(CloudCategory.CM),
            ch = selectCode(CloudCategory.CH)
        )
    }

    /**
     * WMO table 0500 cloud genus digit used in the 8NsChshs group.
     *
     * WMO-No. 306, FM 12, Regulation 12.4.10.6(a): when different genera
     * have bases at the same level, C identifies the genus with the greatest
     * amount; if their amounts are equal, the highest applicable C figure
     * is reported.
     *
     * The combined AC,AS7 UI choice stores one shared layer amount and does
     * not record separate Ac and As amounts. MetCode therefore uses As (C=4)
     * as the deterministic equal-amount fallback, matching AWSPlus. If the
     * observer knows one genus predominates, WMO requires that genus instead.
     *
     * This does not change the separate low/medium/high cloud-table value:
     * AC,AS7 remains CM=7 in [legend].
     */
    fun genusDigit(label: String): Int? {
        val type = label.trim().uppercase()
        return when {
            // Co-located Altocumulus (C=3) + Altostratus (C=4): WMO tie-break -> 4.
            type == "AC,AS7" -> 4
            type.startsWith("CU,SC") -> 8
            type.startsWith("CU") -> 8
            type.startsWith("CB") -> 9
            type.startsWith("SC") -> 6
            type.startsWith("ST") || type.startsWith("FS") -> 7
            type.startsWith("AS") -> 4
            type.startsWith("NS") -> 5
            type.startsWith("AC") -> 3
            type.startsWith("CI") -> 0
            type.startsWith("CS") -> 2
            type.startsWith("CC") -> 1
            else -> null
        }
    }

    /** Height code h (first IRIXhVV digit) for a cloud base height in metres. */
    fun hCodeForHeight(m: Int): String = when {
        m < 50 -> "0"
        m < 100 -> "1"
        m < 200 -> "2"
        m < 300 -> "3"
        m < 600 -> "4"
        m < 1000 -> "5"
        m < 1500 -> "6"
        m < 2000 -> "7"
        m < 2500 -> "8"
        else -> "9"
    }

    /** hshs code (Table hshs) for a height in metres. */
    fun hshsCode(m: Int): Int = when {
        m < 30 -> 0
        m <= 1500 -> m / 30
        m < 1800 -> 50
        m <= 9000 -> 50 + m / 300
        m <= 21000 -> 80 + (m - 9000) / 1500
        else -> 89 // Table 1677: code 89 means strictly greater than 21 000 m.
    }
}
