package com.metcode

/**
 * English station names are stored with each station in StationData.kt.
 * This view remains keyed by WMO to preserve the existing UI API.
 */
object StationEnglishNames {
    val byWmo: Map<String, String>
        get() = StationData.englishNamesByWmo
}
