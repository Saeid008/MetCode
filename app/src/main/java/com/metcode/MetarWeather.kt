package com.metcode

/**
 * Best-fit conversion from WMO SYNOP present-weather code table 4677 to
 * ICAO METAR present-weather groups (Annex 3, Appendix 3, 4.4.2).
 *
 * This is deliberately not a blind 00..99 lookup:
 *  - codes 20..29 describe weather during the previous hour, not current weather;
 *  - some SYNOP codes combine phenomena that METAR distinguishes (dust/sand,
 *    rain/snow/hail), so a unique conversion is not always possible;
 *  - codes with no direct ICAO METAR present-weather equivalent are omitted.
 *
 * One SYNOP code may yield more than one METAR group (e.g. ww=98). The caller
 * combines the selected codes, removes duplicates and enforces the METAR limit
 * of three present-weather groups.
 */
object MetarWeather {

    fun fromSynopWw(ww: Int?, visM: Int? = null): List<String> {
        val groups = when (ww) {
            null -> emptyList()

            // Smoke, haze and widespread dust: lithometeor reporting requires
            // visibility of 5 000 m or less (volcanic ash is a special case,
            // but SYNOP ww=04 cannot distinguish it from smoke).
            4 -> listOf("FU")
            5 -> listOf("HZ")
            6 -> listOf("DU")
            7 -> listOf("BLDU") // ww=07 does not distinguish dust from sand.
            8 -> listOf("PO")
            9 -> listOf("VCDS") // within sight; SYNOP does not tell whether it is at the aerodrome.

            10 -> listOf("BR")
            11, 12 -> listOf("MIFG") // both describe shallow fog below 2 m.
            13 -> listOf("TS") // Lightning detected at the aerodrome: report TS per ICAO.
            // 14..16: precipitation is in sight/nearby, but ww does not say
            // that it is a shower; VCSH must not be invented.
            14, 15, 16 -> emptyList()
            17 -> listOf("TS")
            18 -> listOf("SQ")
            19 -> listOf("FC")

            // 20..29 are past-hour phenomena, absent at observation time.
            // They belong, where required, in the METAR recent-weather
            // supplementary group (RE...), not in the present-weather section.
            in 20..29 -> emptyList()

            // Dust/sandstorm. SYNOP does not tell dust from sand; DS is the
            // conservative default. Severe conditions use the heavy qualifier.
            in 30..32 -> listOf("DS")
            in 33..35 -> listOf("+DS")

            // Blowing/drifting snow: low = DR, high = BL.
            36 -> listOf("DRSN")
            37 -> listOf("DRSN")
            38 -> listOf("BLSN")
            39 -> listOf("BLSN")

            40 -> listOf("VCFG")
            41 -> listOf("BCFG")
            in 42..47 -> listOf("FG")
            48, 49 -> listOf("FZFG")

            // Drizzle.
            50, 51 -> listOf("-DZ")
            52, 53 -> listOf("DZ")
            54, 55 -> listOf("+DZ")
            56 -> listOf("-FZDZ")
            57 -> listOf("FZDZ")
            58 -> listOf("-DZRA")
            59 -> listOf("DZRA")

            // Rain.
            60, 61 -> listOf("-RA")
            62, 63 -> listOf("RA")
            64, 65 -> listOf("+RA")
            66 -> listOf("-FZRA")
            67 -> listOf("FZRA")
            68 -> listOf("-RASN")
            69 -> listOf("RASN")

            // Solid precipitation.
            70, 71 -> listOf("-SN")
            72, 73 -> listOf("SN")
            74, 75 -> listOf("+SN")
            76 -> listOf("IC") // Ice crystals (diamond dust) have the METAR group IC.
            77 -> listOf("SG")
            78 -> emptyList() // Isolated star-like snow crystals: no direct ICAO Annex 3 group.
            79 -> listOf("PL")

            // Showers.
            80 -> listOf("-SHRA")
            81 -> listOf("SHRA")
            82 -> listOf("+SHRA")
            83 -> listOf("-SHRASN")
            84 -> listOf("SHRASN")
            85 -> listOf("-SHSN")
            86 -> listOf("SHSN")
            // WW=87/88 cannot distinguish snow pellets (GS) from ice pellets (PL).
            // WW=89/90 uses asterisked hail without the diameter needed for GR vs GS.
            87, 88, 89, 90 -> emptyList()

            // Thunderstorm in the preceding hour, but not at observation time:
            // report only the precipitation that is still occurring.
            91 -> listOf("-RA")
            92 -> listOf("RA")
            // ww=93/94 combines snow, rain/snow and small hail; the exact
            // precipitation type cannot be recovered from the SYNOP code.
            93, 94 -> emptyList()

            // Keep a TS marker so another selected WW code can supply its
            // missing precipitation type (e.g. WW=60 -> TSRA, WW=70 -> TSSN).
            // Without a precipitation type, TS alone would falsely imply no
            // precipitation; toMetarGroups therefore suppresses the bare marker.
            95, 96, 97, 99 -> listOf("TS")
            // Duststorm/sandstorm is a separate phenomenon group.
            98 -> listOf("TS", "DS")

            else -> emptyList()
        }

        return when (ww) {
            4, 5, 6 -> groups.takeIf { visM != null && visM <= 5000 } ?: emptyList()
            10 -> groups.takeIf { visM != null && visM in 1000..5000 } ?: emptyList()
            // MIFG requires visibility at 2 m to be at least 1 000 m.
            // There is no 10 000 m upper limit in ICAO/WMO regulation 15.8.15.
            11, 12 -> groups.takeIf { visM != null && visM >= 1000 } ?: emptyList()
            in 42..47, 48, 49 -> groups.takeIf { visM != null && visM < 1000 } ?: emptyList()
            else -> groups
        }
    }

    /**
     * Converts selected SYNOP WW codes into METAR groups.
     *
     * The selections are treated as simultaneous. Compatible precipitation
     * types are combined into one group as required by ICAO Annex 3 4.4.2.9(c).
     * Separate phenomena are ordered as precipitation, obscuration, then other,
     * and the METAR limit of three groups is enforced.
     */
    fun toMetarGroups(wwCodes: List<Int>, visM: Int? = null): List<String> {
        val mapped = wwCodes.flatMap { fromSynopWw(it, visM) }.distinct()
        if (mapped.isEmpty()) return emptyList()

        val parsed = mapped.mapNotNull { parsePrecipitation(it) }
        val precipitation = parsed.filter { it.types.isNotEmpty() }
        val needsPrecipitationType = wwCodes.any {
            it in setOf(87, 88, 89, 90, 93, 94, 95, 96, 97, 99)
        }
        if (needsPrecipitationType && precipitation.isEmpty()) {
            // These codes guarantee precipitation but do not always identify
            // its METAR type/size. Never emit a bare TS group in that case.
            return mapped.filter { it != "TS" }
        }
        val hasThunderstorm = mapped.contains("TS")
        val combined = combinePrecipitation(precipitation, hasThunderstorm)

        val groups = if (combined != null) {
            val consumed = precipitation.map { it.original }.toSet() +
                (if (hasThunderstorm && combined.contains("TS")) setOf("TS") else emptySet())
            listOf(combined) + mapped.filter { it !in consumed }
        } else {
            mapped
        }

        return groups.distinct()
            .sortedWith(compareBy<String> { groupOrder(it) })
            .take(3)
    }

    private data class ParsedPrecipitation(
        val original: String,
        val intensity: String,
        val descriptor: String,
        val types: List<String>
    )

    private val precipitationTypes = listOf("DZ", "RA", "SN", "SG", "IC", "PL", "GR", "GS")

    private fun parsePrecipitation(group: String): ParsedPrecipitation? {
        var value = group
        val intensity = when {
            value.startsWith("-") -> { value = value.drop(1); "-" }
            value.startsWith("+") -> { value = value.drop(1); "+" }
            else -> ""
        }
        val descriptor = when {
            value.startsWith("TS") -> "TS"
            value.startsWith("SH") -> "SH"
            value.startsWith("FZ") -> "FZ"
            value.startsWith("DR") -> "DR"
            value.startsWith("BL") -> "BL"
            else -> ""
        }
        value = value.drop(descriptor.length)
        if (value.isEmpty()) return null

        val types = mutableListOf<String>()
        var remaining = value
        while (remaining.isNotEmpty()) {
            val type = precipitationTypes.firstOrNull { remaining.startsWith(it) } ?: return null
            types += type
            remaining = remaining.drop(type.length)
        }
        return ParsedPrecipitation(group, intensity, descriptor, types)
    }

    private fun combinePrecipitation(
        precipitation: List<ParsedPrecipitation>,
        hasThunderstorm: Boolean
    ): String? {
        if (precipitation.isEmpty()) return null

        val descriptors = precipitation.map { it.descriptor }.filter { it.isNotEmpty() }.distinct()
        val hasTsDescriptor = hasThunderstorm || "TS" in descriptors
        val descriptor = when {
            hasTsDescriptor -> {
                // When thunderstorm is observed, TS takes precedence over SH.
                // FZ, DR and BL cannot be applied to the other precipitation
                // components in the same combined group.
                if (descriptors.any { it !in setOf("TS", "SH") }) return null
                "TS"
            }
            descriptors.size > 1 -> return null
            descriptors.size == 1 -> descriptors.single()
            else -> ""
        }

        // DR/BL describe drifting or blowing snow. Keep these as their own
        // precipitation groups; never let their descriptor modify rain or
        // another snow form entered in a different WW field.
        if (descriptor in setOf("DR", "BL") && precipitation.size > 1) return null

        // SH and FZ must apply explicitly and consistently to every component.
        if (descriptor == "SH" && precipitation.any { it.descriptor != "SH" }) return null
        if (descriptor == "FZ" && precipitation.any { it.descriptor != "FZ" }) return null
        if (descriptor == "TS" && precipitation.any { it.descriptor !in setOf("", "TS", "SH") }) return null

        val types = precipitation.flatMap { it.types }.distinct()
        val allowed = when (descriptor) {
            "TS", "SH" -> setOf("RA", "SN", "PL", "GS", "GR")
            "FZ" -> setOf("DZ", "RA")
            else -> precipitationTypes.toSet()
        }
        if (types.any { it !in allowed }) return null
        if ("GS" in types && "GR" in types) return null

        // For mixed precipitation, one intensity applies to the total amount.
        // Keep a sign only when all selected components agree; otherwise the
        // total intensity cannot be inferred safely from the separate WW codes.
        val intensity = precipitation.map { it.intensity }.distinct().singleOrNull() ?: ""
        return intensity + descriptor + types.joinToString("")
    }

    private fun groupOrder(group: String): Int {
        val code = group.removePrefix("-").removePrefix("+")
        // Blowing/drifting snow is reported as its own obscuration group,
        // after precipitation and before other phenomena (e.g. SQ).
        if (code == "BLSN" || code == "DRSN") return 1
        if (parsePrecipitation(group)?.types?.isNotEmpty() == true) return 0
        return when (code) {
            "BR", "FG", "BCFG", "MIFG", "PRFG", "FZFG", "VCFG",
            "FU", "HZ", "DU", "SA", "VA", "BLDU", "BLSA",
            "DRDU", "DRSA" -> 1
            else -> 2
        }
    }

    /**
     * A current phenomenon exists, but the SYNOP code cannot be represented
     * faithfully by an ICAO METAR present-weather group. Avoid falsely using
     * CAVOK in those cases.
     */
    fun hasUnmappedCurrentWeather(ww: Int?): Boolean =
        ww != null && ww in setOf(14, 15, 16, 78, 87, 88, 89, 90, 93, 94, 95, 96, 97, 99)
}
