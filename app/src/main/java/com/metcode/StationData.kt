package com.metcode

import android.content.Context

/**
 * Station catalog source and runtime repository.
 *
 * MANUAL EDITING FORMAT:
 * Add exactly one station per line inside RAW, using these eight pipe-separated fields:
 * Persian name including its WMO suffix | WMO (unique 5 digits) | ICAO (4 uppercase letters/digits)
 * | elevation in metres | latitude in decimal degrees | longitude in decimal degrees
 * | English station name | provincial-centre ICAO (must exist in this catalog's ICAO column).
 *
 * Example:
 * نهبندان - 40827|40827|KHMA|1188|31.53|60.03|Nehbandan|OIMB
 *
 * Field order is significant. Do not add a header row or use "|" inside a field.
 * Rows may be added, removed, or reordered. Province-centre mapping is stored per row,
 * so it no longer depends on station ordering or province-start markers.
 * WMO is the stable identity used to match stations after an online update.
 */
data class StationRecord(
    val name: String,
    val wmo: String,
    val icao: String,
    val elevationM: Double,
    val latitude: Double,
    val longitude: Double,
    val englishName: String,
    val provinceCenterIcao: String
)

object StationData {

    const val REMOTE_SOURCE_URL =
        "https://raw.githubusercontent.com/Saeid008/MetCode/main/app/src/main/java/com/metcode/StationData.kt"

    internal const val CACHE_PREFERENCES = "metcode_station_catalog"
    internal const val CACHE_ROWS_KEY = "station_rows"
    internal const val CACHE_LAST_UPDATED_KEY = "last_updated_at"

    private data class Snapshot(
        val records: List<StationRecord>,
        val names: List<String>,
        val wmo: List<String>,
        val icao: List<String>,
        val heightsM: List<Double>,
        val latN: List<Double>,
        val lonE: List<Double>,
        val provinceCenterIcao: List<String>,
        val englishNamesByWmo: Map<String, String>
    )

    @Volatile
    private var current = buildSnapshot(parseRows(RAW))

    val records: List<StationRecord> get() = current.records
    val names: List<String> get() = current.names
    val wmo: List<String> get() = current.wmo
    val icao: List<String> get() = current.icao
    val heightsM: List<Double> get() = current.heightsM
    val latN: List<Double> get() = current.latN
    val lonE: List<Double> get() = current.lonE
    val provinceCenterIcao: List<String> get() = current.provinceCenterIcao
    val englishNamesByWmo: Map<String, String> get() = current.englishNamesByWmo

    /** Loads the last valid downloaded catalog before an Activity builds station selectors. */
    fun loadCached(context: Context) {
        val cachedRows = context.getSharedPreferences(CACHE_PREFERENCES, Context.MODE_PRIVATE)
            .getString(CACHE_ROWS_KEY, null) ?: return
        try {
            current = buildSnapshot(parseRows(cachedRows))
        } catch (_: Exception) {
            // Keep the valid built-in catalog if the saved cache is damaged or incompatible.
        }
    }

    /** Extracts only the RAW table from the published StationData.kt source; downloaded Kotlin is never executed. */
    fun parseRemoteSource(source: String): List<StationRecord> {
        val delimiter = "\"\"\""
        val opening = "private const val RAW = " + delimiter
        val start = source.indexOf(opening)
        require(start >= 0) { "The remote StationData.kt file does not contain the expected RAW table." }
        val dataStart = start + opening.length
        val end = source.indexOf(delimiter, dataStart)
        require(end >= 0) { "The remote StationData.kt RAW table is not closed." }
        return parseRows(source.substring(dataStart, end))
    }

    /** Parses and validates the documented eight-column station format. */
    fun parseRows(source: String): List<StationRecord> {
        val parsed = source.lineSequence().mapIndexedNotNull { lineIndex, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                null
            } else {
                val fields = line.split('|').map { it.trim() }
                require(fields.size == 8) {
                    "Station row " + (lineIndex + 1) + " must contain exactly 8 fields."
                }
                val record = StationRecord(
                    name = fields[0],
                    wmo = fields[1],
                    icao = fields[2].uppercase(),
                    elevationM = fields[3].toDoubleOrNull()
                        ?: throw IllegalArgumentException("Invalid elevation at station row " + (lineIndex + 1)),
                    latitude = fields[4].toDoubleOrNull()
                        ?: throw IllegalArgumentException("Invalid latitude at station row " + (lineIndex + 1)),
                    longitude = fields[5].toDoubleOrNull()
                        ?: throw IllegalArgumentException("Invalid longitude at station row " + (lineIndex + 1)),
                    englishName = fields[6],
                    provinceCenterIcao = fields[7].uppercase()
                )
                require(record.name.isNotBlank()) { "Station name is empty at row " + (lineIndex + 1) }
                require(record.wmo.matches(Regex("[0-9]{5}"))) {
                    "WMO must contain exactly five digits at row " + (lineIndex + 1)
                }
                require(record.name.endsWith(" - " + record.wmo)) {
                    "The Persian display name must end with ' - WMO' at row " + (lineIndex + 1)
                }
                require(record.icao.matches(Regex("[A-Z0-9]{4}"))) {
                    "ICAO must contain four uppercase letters/digits at row " + (lineIndex + 1)
                }
                require(record.elevationM.isFinite() && record.elevationM in -1000.0..9000.0) {
                    "Elevation is outside the accepted range at row " + (lineIndex + 1)
                }
                require(record.latitude.isFinite() && record.latitude in -90.0..90.0) {
                    "Latitude is outside -90..90 at row " + (lineIndex + 1)
                }
                require(record.longitude.isFinite() && record.longitude in -180.0..180.0) {
                    "Longitude is outside -180..180 at row " + (lineIndex + 1)
                }
                require(record.englishName.isNotBlank()) {
                    "English name is empty at row " + (lineIndex + 1)
                }
                require(record.provinceCenterIcao.matches(Regex("[A-Z0-9]{4}"))) {
                    "Province-centre ICAO must contain four uppercase letters/digits at row " + (lineIndex + 1)
                }
                record
            }
        }.toList()

        require(parsed.isNotEmpty()) { "The station catalog is empty." }
        require(parsed.size <= 3000) { "The station catalog exceeds the supported 3000 records." }
        require(parsed.map { it.wmo }.distinct().size == parsed.size) {
            "Duplicate WMO identifiers exist in the station catalog."
        }
        val availableIcao = parsed.map { it.icao }.toSet()
        require(parsed.all { it.provinceCenterIcao in availableIcao }) {
            "A province-centre ICAO does not match any station ICAO in the catalog."
        }
        return parsed
    }

    /** Converts validated records back to the exact documented eight-column row format. */
    fun serializeRows(stations: List<StationRecord>): String = stations.joinToString("\n") { station ->
        listOf(
            station.name, station.wmo, station.icao, station.elevationM.toString(),
            station.latitude.toString(), station.longitude.toString(), station.englishName,
            station.provinceCenterIcao
        ).joinToString("|")
    }

    internal fun replaceCatalog(stations: List<StationRecord>) {
        current = buildSnapshot(stations)
    }

    fun recordForName(name: String): StationRecord? = current.records.firstOrNull { it.name == name }
    fun recordForWmo(wmo: String): StationRecord? = current.records.firstOrNull { it.wmo == wmo }

    private fun buildSnapshot(stations: List<StationRecord>): Snapshot {
        val safe = stations.toList()
        return Snapshot(
            records = safe,
            names = safe.map { it.name },
            wmo = safe.map { it.wmo },
            icao = safe.map { it.icao },
            heightsM = safe.map { it.elevationM },
            latN = safe.map { it.latitude },
            lonE = safe.map { it.longitude },
            provinceCenterIcao = safe.map { it.provinceCenterIcao },
            englishNamesByWmo = safe.associate { it.wmo to it.englishName }
        )
    }

    private const val RAW = """
آذر شهر - 18113|18113|AZTZ|1387|37.75|45.983|Azarshahr|OITT
اهر - 40704|40704|AZTA|1391|38.433|47.067|Ahar|OITT
بستان آباد - 99248|99248|AZTO|1741|37.852|46.844|Bostanabad|OITT
بناب - 99239|99239|AZTB|1281|37.37|46.052|Bonab|OITT
تبریز - 40706|40706|OITT|1361|38.122514|46.233848|Tabriz|OITT
تبریز-شرق - 99234|99234|AZTG|1510|38.055|46.338|Tabriz East|OITT
جلفا - 40702|40702|AZTJ|736|38.932|45.607|Julfa|OITT
خسروشاه - 99244|99244|AZTR|1329|37.976|46.047|Bara'lu|OITT
سراب - 40710|40710|AZTS|1682|37.935|47.508|Sarab|OITT
سهند - 40707|40707|OITV|1695|37.924|46.157|Sahand|OITT
شبستر - 99227|99227|AZTE|1385|38.172|45.684|Shabestar|OITT
عجب شیر - 99236|99236|AZTI|1310|37.509|45.865|Ajab Shir|OITT
مراغه - 40713|40713|OITM|1342|37.348|46.146|Maragheh|OITT
مرند - 99220|99220|AZTM|1548|38.381|45.77|Marand|OITT
ملکان - 99284|99284|AZTL|1302|37.169|46.095|Malekan|OITT
میانه - 40716|40716|AZTY|1111|37.421|47.732|Mianeh|OITT
هریس - 99228|99228|AZTH|1964|38.267|47.103|Heris|OITT
هوراند - 18038|18038|AZTN|1175|38.85|47.37|Hurand|OITT
ورزقان - 99226|99226|AZTV|1675|38.504|46.668|Varzaqan|OITT
چاراویماق - 99283|99283|AZTC|1920|37.13|46.97|Qarah Aghaj Bazar|OITT
کلیبر - 40711|40711|AZTK|1180|38.867|47.017|Kaleybar|OITT
ارومیه - 40712|40712|OITR|1328|37.658|45.056|Urmia|OITR
اشنویه - 99288|99288|AZUO|1416|37.06|45.14|Oshnaviyeh|OITR
بوکان - 99332|99332|AZUB|1386|36.53|46.23|Bukan|OITR
تکاب - 40728|40728|AZUT|1817|36.39|47.1|Takab|OITR
خوی - 40703|40703|AZUH|1103|38.56|44.99|Khoy|OITR
خوی(فرودگاه) - 88104|88104|OITK|1194|38.424|44.972|Khoy Airport|OITR
نازلو - 99256|99256|AZUZ|1363|37.65|44.97|Nazlu|OITR
سردشت - 40725|40725|AZUS|1557|36.15|45.48|Sardasht|OITR
سلماس - 40722|40722|AZUA|1339|38.22|44.85|Salmas|OITR
شاهین دژ - 99314|99314|AZUD|1395|36.667|46.576|Shahin Dezh|OITR
فرودگاه ماکو - 88102|88102|OITU|1165|39.185|44.935|Maku Airport|OITR
قره ضیا الدین - 99214|99214|AZUG|1171|38.91|45.008|Qarah Zia od Din|OITR
ماکو - 40701|40701|AZUU|1411|39.379|44.392|Maku|OITR
مهاباد - 40726|40726|AZUM|1352|36.753|45.715|Mahabad|OITR
میاندوآب - 99292|99292|AZUI|1300|36.967|46.05|Miandoab|OITR
نقده - 99278|99278|AZUN|1307|36.946|45.413|Naqadeh|OITR
پلدشت - 99203|99203|AZUL|792|39.32|45.07|Poldasht|OITR
پیرانشهر - 40724|40724|AZUP|1444|36.698|45.147|Piranshahr|OITR
چالدران - 99209|99209|AZUJ|1888|39.06|44.41|Seyah Cheshmeh|OITR
اردبیل - 40708|40708|ARAD|1335|38.219|48.329|Ardabil|ARAD
اردبیل-فرودگاه - 88107|88107|OITL|1314|38.33|48.417|Ardabil Airport|ARAD
اولتان-کشاورزی - 99201|99201|ARAL|73|39.6|47.77|Owltan Agricultural Station|ARAD
بیله سوار - 99202|99202|ARAB|101|39.365|48.319|Bileh Savar|ARAD
خلخال - 40717|40717|OIGK|1797|37.609|48.538|Khalkhal|ARAD
سرعین - 99231|99231|ARAS|1658|38.147|48.081|Sara'eyn|ARAD
فیروز آباد-اردبیل - 99263|99263|ARAF|1176|37.589|48.236|Firuzabad (Ardabil)|ARAD
مشکین شهر - 40705|40705|ARAM|1244|38.35|47.46|Meshgin Shahr|ARAD
نمین - 99232|99232|ARAN|1479|38.42|48.491|Namin|ARAD
نیر - 99233|99233|ARAI|1593|38.037|48.025|Nir|ARAD
پارس آباد - 40700|40700|OITP|78|39.608|47.877|Parsabad|ARAD
گرمی - 40714|40714|ARAG|749|39.051|48.057|Germi|ARAD
اردستان - 40799|40799|ESEA|1256|33.355|52.376|Ardestan|ESEQ
اصفهان - 40800|40800|ESEQ|1550|32.518|51.707|Isfahan|ESEQ
اصفهان-فرودگاه - 40802|40802|OIFM|1552|32.493|51.863|Isfahan Airport|ESEQ
خوانسار - 99482|99482|ESEO|2308|33.209|50.322|Khansar|ESEQ
خور و بیابانک - 40789|40789|ESEK|842|33.77|55.081|Khor and Biabanak|ESEQ
داران - 40787|40787|ESED|2290|32.988|50.407|Daran|ESEQ
دهاقان - 18162|18162|XXXX|2060|31.935|51.635|Dehaqan|ESEQ
دهق - 99484|99484|ESEH|1942|33.097|50.975|Dehaq|ESEQ
زرین شهر - 99507|99507|ESEZ|1714|32.399|51.378|Zarrin Shahr|ESEQ
سمیرم - 99515|99515|ESEI|2460|31.418|51.549|Semirom|ESEQ
شهرضا - 40815|40815|ESES|1858|31.982|51.81|Shahreza|ESEQ
فریدونشهر - 99489|99489|ESEF|2490|32.94|50.127|Fereydunshahr|ESEQ
مبارکه - 99506|99506|ESEE|1680|32.359|51.451|Mobarakeh|ESEQ
مورچه خورت - 99449|99449|ESER|1673|33.079|51.481|Murcheh Khowrt|ESEQ
میمه - 99447|99447|ESEM|2011|33.452|51.175|Meymeh|ESEQ
نایین - 40801|40801|ESEN|1574|32.851|53.079|Na'in|ESEQ
نجف آباد - 99497|99497|ESEJ|1636|32.604|51.389|Najafabad|ESEQ
نطنز - 99421|99421|ESET|1691|33.49|51.931|Natanz|ESEQ
ورزنه - 99505|99505|ESEV|1450|32.433|52.617|Varzaneh|ESEQ
چادگان - 99452|99452|ESEC|2149|32.757|50.65|Chadegan|ESEQ
چوپانان - 99473|99473|ESEP|896|33.611|54.379|Chupanan|ESEQ
کاشان - 40785|40785|OIFK|955|33.967|51.48|Kashan|ESEQ
کبوترآباد - 40803|40803|ESEB|1542|32.515|51.834|Kabutarabad|ESEQ
گلپایگان - 99417|99417|ESEG|1670|33.477|50.261|Golpayegan|ESEQ
اشتهارد - 99377|99377|ALKE|1168|35.720972|50.387972|Eshtehard|ALKK
کرج-شهرک صنعتی - 18622|18622|ALXR|1455|35.919|50.856|Karaj Industrial Town|ALKK
طالقان - 99321|99321|ALKT|1857|36.18|50.77|Taleqan|ALKK
هشتگرد - 99396|99396|ALKH|1613|36.006|50.747|Hashtgerd|ALKK
پیام-فرودگاه - 88125|88125|OIIP|1260|35.765|50.84|Payam International Airport|ALKK
کرج - 40752|40752|ALKK|1293|35.807|50.954|Karaj|ALKK
کرج-کشاورزی - 99373|99373|ALKA|1261|35.78|50.938|Karaj Agricultural Station|ALKK
آبدانان - 99488|99488|ILIB|920|32.996|47.423|Abdanan|OICI
ایلام - 40780|40780|OICI|1337|33.588|46.398|Ilam|OICI
ایوان غرب - 99433|99433|ILIE|1290|33.763|46.36|Eyvan-e Gharb|OICI
دره شهر - 40842|40842|ILIA|670|33.137|47.408|Darreh Shahr|OICI
دهلران - 40796|40796|ILID|232|32.681|47.281|Dehloran|OICI
سرابله - 99466|99466|ILIS|1045|33.792|46.579|Sarableh|OICI
لومار - 99463|99463|ILIL|850|33.56|46.829|Lumar|OICI
مهران - 40781|40781|OICM|150|33.115|46.176|Mehran|OICI
برازجان - 99600|99600|BUBO|90|29.27|51.22|Borazjan|OIBB
بندر دیلم - 40846|40846|BUBE|4|30.05|50.17|Bandar-e Deylam|OIBB
بندر گناوه - 99594|99594|BUBG|4|29.56|50.51|Bandar-e Genaveh|OIBB
بوشهر-ساحلی - 40857|40857|BUBB|8|28.904|50.821|Bushehr Coastal Station|OIBB
بوشهر-فرودگاه - 40858|40858|OIBB|9|28.96|50.82|Bushehr Airport|OIBB
جزیره خارک - 40845|40845|OIBQ|4|29.265|50.315|Kharg Island|OIBB
جم - 88187|88187|OIBJ|659|27.816|52.356|Jam|OIBB
عسلویه-فرودگاه - 88188|88188|OIBP|6|27.48|52.62|Asaluyeh Airport|OIBB
آبعلی - 40755|40755|TETB|2465|35.771|51.987|Ab'ali|OIII
تهران مهرآباد - 40754|40754|OIII|1191|35.693|51.309|Tehran-Mehrabad|OIII
تهران-شمیران - 40751|40751|TETG|1549|35.799|51.485|Shemiran|OIII
تهران-ژئوفیزیک - 99331|99331|TETO|1419|35.747|51.387|Tehran|OIII
دماوند - 99369|99369|TETD|2051|35.716|52.053|Damavand|OIII
شهریار - 99375|99375|TETS|1163|35.664|51.02|Shahriar|OIII
فرودگاه امام خمینی - 40777|40777|OIIE|990|35.417|51.167|Imam Khomeini International Airport|OIII
فیروزکوه - 40756|40756|TETF|1976|35.75|52.733|Firuzkuh|OIII
لواسان - 99366|99366|TETA|1863|35.832|51.642|Lavasan|OIII
ورامین - 99406|99406|TETV|973|35.317|51.65|Varamin|OIII
چیتگر - 99320|99320|TETC|1305|35.75|51.171|Shahrak-e Chitgar-e Shomali|OIII
ایلبگی - 99503|99503|CHSP|2073|32.5|50.895|Ilbegi|OIFS
اردل - 99518|99518|CHSR|1873|32.013|50.663|Ardal|OIFS
بروجن - 99459|99459|CHSB|2247|31.979|51.299|Borujen|OIFS
بلداجی - 99523|99523|CHSO|2247|31.931|51.061|Boldaji|OIFS
سامان - 99504|99504|CHSA|2060|32.437|50.875|Saman|OIFS
شهر کرد - 40798|40798|OIFS|2054|32.293|50.84|Shahrekord|OIFS
فارسان - 99512|99512|CHSS|2071|32.275|50.565|Farsan|OIFS
فرخ شهر - 99509|99509|CHSF|2071|32.298|50.931|Farrokh Shahr|OIFS
لردگان - 40814|40814|CHSV|1611|31.503|50.833|Lordegan|OIFS
کوهرنگ - 40797|40797|CHSK|2285|32.458|50.125|Malekabad|OIFS
اسفدن - 19180|19180|OIES|1201|33.65|59.781|Esfeden|OIMB
اسلامیه - 19052|19052|OIME|1312|34.02139|58.23361|Eslamiyeh|OIMB
باقران - 19394|19394|KHBG|1983|32.8025|59.17722|Havanan|OIMB
بشرویه - 99407|99407|KHMY|879|33.86666|57.43333|Boshruyeh|OIMB
بندان - 19516|19516|KHXB|726|31.387|60.7273|Bandan|OIMB
بیرجند - 40809|40809|OIMB|1504|32.89056|59.28361|Birjand|OIMB
حاجی آباد - 99402|99402|KHBH|1024|33.6334|59.91667|Hajjiabad|OIMB
خوسف - 19261|19261|KHXK|1311|32.785375|58.896726|Khusf|OIMB
درح - 19263|19263|KHXH|1131|32.29|60.49|Doreh|OIMB
اسدیه - 99442|99442|KHBY|1500|32.55|60.01|Asadiyeh|OIMB
ده سلم - 99536|99536|KHBD|815|31.2|59.31667|Deh-e Salm|OIMB
زهان - 99448|99448|KHBN|1714|33.42|59.81|Zohan|OIMB
سرایان - 99401|99401|KHBA|1405|33.86666|58.46667|Sarayan|OIMB
سربیشه - 99499|99499|KHSR|1846|32.61666|59.78333|Sarbisheh|OIMB
سه قلعه - 19125|19125|KHGH|1303|33.675|58.3944|Seh Qal`eh|OIMB
طبس - 40791|40791|YAYT|711|33.60361|56.95083|Tabas|OIMB
طبس-فرودگاه - 88150|88150|OIMT|690|33.66806|56.8975|Tabas Airport|OIMB
علی اباد زارعین - 19262|19262|KHXA|1219|32.211142|58.919576|`Aliabad-e Zare`in|OIMB
فردوس - 40792|40792|KHMF|1293|34.03056|58.18417|Ferdows|OIMB
قائن - 40793|40793|KHMG|1432|33.74055|59.17611|Qa'en|OIMB
نهبندان - 40827|40827|KHMA|1188|31.53|60.03|Nehbandan|OIMB
بجستان - 99436|99436|KHMC|1293|34.5|58.159|Bajestan|OIMM
بردسکن - 99356|99356|KHMB|985|35.267|57.967|Bardaskan|OIMM
تایباد - 99434|99434|KHMD|900|34.75|60.76|Taybad|OIMM
تربت جام - 40806|40806|KHMJ|950|35.295|60.565|Torbat-e Jam|OIMM
تربت حیدریه - 40762|40762|KHMH|1451|35.332|59.206|Torbat-e Heydariyeh|OIMM
جغتای - 99324|99324|KHMT|1335|36.633|57.067|Joghtay|OIMM
خواف - 40837|40837|KHMK|998|34.583|60.15|Khvaf|OIMM
درگز - 40807|40807|KMDA|514|37.467|59.067|Dargaz|OIMM
سبزوار - 40743|40743|KHME|962|36.207|57.649|Sabzevar|OIMM
سبزوار(فرودگاه) - 88122|88122|OIMS|938|36.171|57.599|Sabzevar Airport|OIMM
سرخس - 40741|40741|OIMC|278|36.537|61.149|Sarakhs|OIMM
فاروج - 99266|99266|KHBF|1196|37.221|58.227|Faruj|OIMM
فریمان - 40825|40825|KHMI|1472|35.65|59.833|Fariman|OIMM
قوچان - 40740|40740|KHMO|1270|37.117|58.45|Quchan|OIMM
مشهد - 40745|40745|OIMM|999|36.16|59.38|Mashhad|OIMM
نیشابور - 40746|40746|KHMR|1213|36.267|58.8|Neyshabur|OIMM
کاشمر - 40763|40763|OIMQ|1110|35.271|58.473|Kashmar|OIMM
کلات نادر - 99289|99289|KHML|890|36.98|59.76|Kalat-e Naderi|OIMM
کوه سرخ - 99315|99315|KHMU|1724|35.48|58.47|Kohneh-ye Sorkh|OIMM
گلمکان - 40744|40744|OIMU|1176|36.483|59.283|Golmakan|OIMM
گناباد - 40778|40778|OIMD|1056|34.35|58.683|Gonabad|OIMM
اسفراین - 99287|99287|KHBS|1203|37.05|57.483|Esfarayen|OIMN
بجنورد - 40723|40723|OIMN|1075|37.488|57.298|Bojnord|OIMN
جاجرم - 99295|99295|KHBJ|969|36.962|56.338|Jajarm|OIMN
راز - 99245|99245|KHBZ|1278|37.939|57.101|Raz|OIMN
شیروان - 99270|99270|OIMW|1051|37.43|57.83|Shirvan|OIMN
مانه و سملقان - 99262|99262|KHBM|762|37.565|56.945|Naderabad|OIMN
آبادان - 40831|40831|OIAA|7|30.37|48.22|Abadan|OIAW
آغاجاری - 99538|99538|KHAG|143|30.7|49.83|Aghajari|OIAW
امیدیه-آغاجاری - 40833|40833|OIAG|27|30.743|49.688|Omidieh-Aghajari|OIAW
اهواز - 40811|40811|OIAW|22|31.344|48.744|Ahvaz|OIAW
اهواز-کشاورزی - 99535|99535|KHAA|12|31.25|48.55|Ahvaz Agricultural Station|OIAW
ایذه - 99455|99455|KHAZ|833|31.848|49.854|Izeh|OIAW
بستان - 40810|40810|KHAB|8|31.708|48.01|Bostan|OIAW
بندر ماهشهر - 40832|40832|OIAM|6|30.546|49.159|Bandar Mahshahr|OIAW
بهبهان - 40834|40834|KHAE|313|30.606|50.217|Behbahan|OIAW
حسینیه - 99493|99493|KHAO|354|32.67|48.254|Hoseyniyeh|OIAW
دهدز - 99527|99527|KHAD|1457|31.708|50.281|Dehdez|OIAW
رامهرمز - 40813|40813|OIAR|150|31.273|49.596|Ramhormoz|OIAW
شادگان - 99456|99456|KHAN|3|30.657|48.642|Shadegan|OIAW
شوش - 99514|99514|KHAU|65|32.194|48.239|Shush|OIAW
شوشتر - 99446|99446|KHAQ|67|32.05|48.833|Shushtar|OIAW
صفی آباد-دزفول - 40794|40794|KHAS|83|32.253|48.433|Safi-Abad Dezful|OIAW
لالی - 99508|99508|KHAL|365|32.336|49.1|Lali|OIAW
مسجد سلیمان - 40812|40812|OIAI|320|31.983|49.241|Masjed Soleyman|OIAW
هندیجان - 99537|99537|KHAH|3|30.249|49.706|Hendijan|OIAW
گتوند - 99513|99513|KHAT|70|32.223|48.809|Gotvand|OIAW
آب بر - 99298|99298|ZAZB|625|36.93|48.94|Abbar|ZAZN
خدابنده - 40733|40733|ZAZK|1898|36.144|48.589|Khodabandeh|ZAZN
خرم دره - 40730|40730|ZAZR|1578|36.195|49.211|Khorramdarreh|ZAZN
دانشگاه زنجان - 99312|99312|ZAZD|1579|36.688|48.397|Zanjan|ZAZN
زنجان - 40729|40729|ZAZN|1659|36.66|48.522|Zanjan|ZAZN
زنجان-فرودگاه - 88118|88118|OITZ|1641|36.772|48.371|Zanjan Airport|ZAZN
ماسوله - 99281|99281|GIRO|1081|37.15|48.983|Masuleh|ZAZN
ماه نشان - 40715|40715|ZAZM|1284|36.74|47.684|Mahneshan|ZAZN
گرماب - 99335|99335|ZAZG|1632|35.849|48.211|Garm Ab|ZAZN
ایوانکی - 99405|99405|SESI|1065|35.339|52.079|Eyvanekey|SESM
بیارجمند - 40742|40742|SESB|1099|36.086|55.805|Biarjomand|SESM
دامغان - 40761|40761|OIIU|1155|36.149|54.323|Damghan|SESM
رضوان - 99277|99277|SESR|1356|37.189|55.797|Rezvan|SESM
سمنان - 40757|40757|SESM|1127|35.588|53.422|Semnan|SESM
شاهرود - 40739|40739|SESS|1322|36.38|54.929|Shahroud|SESM
شاهرود(فرودگاه) - 88120|88120|OIMJ|1288|36.38|54.929|Shahroud Airport|SESM
شهمیرزاد - 99386|99386|SESH|1969|35.767|53.35|Shahmirzad|SESM
فرودگاه سمنان - 88130|88130|OIIS|1116|35.59|53.491|Semnan Airport|SESM
میامی - 99336|99336|SESE|1083|36.414|55.633|Meyami|SESM
گرمسار - 40758|40758|SESG|885|35.243|52.36|Garmsar|SESM
ایرانشهر - 40879|40879|OIZI|591|27.23|60.718|Iranshahr|OIZH
خاش - 40870|40870|OIZK|1427|28.22|61.19|Khash|OIZH
دلگان - 40885|40885|SYZD|390|27.483|59.45|Galmurti|OIZH
راسک - 99650|99650|SYZR|406|26.233|61.4|Rasak|OIZH
زابل - 40829|40829|OIZB|489|31.089|61.543|Zabol|OIZH
زاهدان - 40856|40856|OIZH|1370|29.472|60.9|Zahedan|OIZH
زهک - 99623|99623|SYZZ|495|30.9|61.683|Zehak|OIZH
سراوان - 40878|40878|OIZS|1182|27.39|62.319|Saravan|OIZH
مهرستان - 40874|40874|SYZA|1271|27.133|61.667|Mehrestan|OIZH
میرجاوه - 99608|99608|OIZM|836|29.017|61.433|Mirjaveh|OIZH
نصرت آباد - 99586|99586|SYZO|1127|29.85|59.983|Nosratabad|OIZH
نیک شهر - 40895|40895|SYZN|510|26.233|60.2|Nikshahr|OIZH
چابهار - 40898|40898|SYZC|8|25.281|60.651|Chabahar|OIZH
آباده - 40818|40818|OISA|2030|31.198|52.617|Abadeh|OISS
ابرکوه - 99539|99539|YAYK|1536|31.12|53.227|Abarkuh|OISS
ارسنجان - 99579|99579|FASR|1703|29.936|53.279|Arsanjan|OISS
استهبان - 99607|99607|FAES|1690|29.141|54.049|Estahban|OISS
اقلید فارس - 40828|40828|FASL|2300|30.9|52.63|Eqlid|OISS
ایزدخواست - 99516|99516|FAEI|2188|31.53|52.128|Izad Khvast|OISS
بوانات - 99561|99561|FASV|2231|30.476|53.609|Bavanat|OISS
تخت جمشید - 99575|99575|FAST|1605|29.92|52.889|Persepolis|OISS
جهرم - 99646|99646|FASJ|1082|28.484|53.534|Jahrom|OISS
جهرم-فرودگاه - 88184|88184|OISJ|1031|28.586|53.592|Jahrom Airport|OISS
حسن آباد داراب - 40862|40862|OISE|1098|28.79|54.296|Darab|OISS
خفر - 99612|99612|FSKH|1332|29.006|53.078|Khafr|OISS
خنج - 99638|99638|FAKH|674|28.886|52.552|Khonj|OISS
درودزن - 40844|40844|FSSA|1650|30.183|52.465|Dorudzan|OISS
زرقان - 40847|40847|OISO|1596|29.778|52.704|Zarqan|OISS
زرین دشت - 99590|99590|FAZA|1029|28.365|54.429|Zarrin Dasht|OISS
سروستان - 99597|99597|FAAR|1552|29.284|53.22|Sarvestan|OISS
سپیدان - 99566|99566|FASP|2201|30.234|52.007|Ardakan|OISS
شیراز - 40848|40848|OISS|1484|29.545|52.603|Shiraz|OISS
صفاشهر - 40855|40855|FASA|2251|30.591|53.156|Safashahr|OISS
فراشبند - 40864|40864|OISH|782|28.813|52.117|Farrashband|OISS
فسا - 40859|40859|OISF|1288|28.899|53.719|Fasa|OISS
فورگ - 99601|99601|FAOG|891|28.34|55.124|Furg|OISS
فیروز آباد - 99630|99630|FASF|1362|28.886|52.552|Firuzabad|OISS
قیروکارزین - 99634|99634|OISQ|746|28.478|53.059|Qir|OISS
لار - 40873|40873|OISL|792|27.67|54.375|Lar|OISS
لامرد - 88190|88190|OISR|405|27.364|53.203|Lamerd Airport|OISS
نور آباد ممسنی - 99580|99580|FASO|972|30.072|51.538|Mamasani Sofla|OISS
نیریز - 40869|40869|FASN|1632|29.187|54.352|Neyriz|OISS
کازرون - 40861|40861|OISK|840|29.6|51.651|Kazerun|OISS
آبیک - 99368|99368|GHGY|1226|36.019|50.538|Abyek|OIIK
آوج - 99310|99310|GHGA|2035|35.563|49.218|Avaj|OIIK
بویین زهرا - 99327|99327|GHGB|1282|35.774|50.067|Zahra|OIIK
تاکستان - 99367|99367|GHGT|1283|36.053|49.678|Takestan|OIIK
رازمیان - 99301|99301|GHGR|982|36.539|50.206|Razmian|OIIK
سیردان - 99319|99319|GHGS|1100|36.65|49.186|Sirdan|OIIK
قزوین - 40731|40731|OIIK|1279|36.245|50.045|Qazvin|OIIK
معلم کلایه - 99303|99303|GHGM|1629|36.447|50.488|Mo'allem Kalayeh|OIIK
کوهین - 99365|99365|GHGK|1549|36.379|49.647|Kuhin|OIIK
سلفچگان - 40887|40887|QOQS|1381|34.484|50.469|Salafchegan|QOQM
قم - 40770|40770|QOQM|879|34.774|50.855|Qom|QOQM
کهک - 99440|99440|QOQK|1403|34.403|50.869|Kahak|QOQM
کوشک نصرت - 99414|99414|QOQH|948|35.091|50.899|Kushk|QOQM
کوه سفید - 99426|99426|QOQE|853|34.783|51.183|Kuh-e Sefid|QOQM
بانه - 99280|99280|KORA|1600|36.007|45.895|Baneh|OICS
بیجار - 40748|40748|KORB|1883|35.886|47.621|Bijar|OICS
زرینه - 40749|40749|KORZ|2143|36.06|46.914|Zarrineh Owbatu|OICS
سقز - 40727|40727|OITS|1523|36.221|46.311|Saqqez|OICS
سنندج - 40747|40747|OICS|1373|35.15|47.0|Sanandaj|OICS
قروه - 40772|40772|KORG|1906|35.18|47.786|Qorveh|OICS
مریوان - 40750|40750|KORM|1287|35.497|46.152|Marivan|OICS
هزارکانیان - 99382|99382|KORH|1894|35.765|46.812|Hezar Kanian|OICS
کامیاران - 99425|99425|KORK|1404|34.788|46.894|Kamyaran|OICS
ارزوئیه - 99625|99625|KEOR|1055|28.45|56.35|Orzu'iyeh|OIKK
انار - 40839|40839|OIKE|1409|30.88|55.25|Anar|OIKK
بافت - 40853|40853|KEKB|2278|29.239|56.58|Baft|OIKK
بردسیر - 99576|99576|KKBA|2050|29.933|56.567|Bardsir|OIKK
بم - 40854|40854|KEBA|1067|29.08|58.35|Bam|OIKK
بم-فرودگاه - 88179|88179|OIKM|967|29.079|58.451|Bam Airport|OIKK
جیرفت - 99550|99550|KEKF|722|28.701|57.759|Jiroft|OIKK
جیرفت(فرودگاه) - 88180|88180|OIKJ|775|28.729|57.672|Jiroft Airport|OIKK
جیرفت-میانده - 40866|40866|KEMI|639|28.58|57.82|Miandeh|OIKK
خضری - 99546|99546|KHBK|1574|31.030278|58.803056|Khezri|OIKK
راور - 99534|99534|KERA|1192|31.25|56.81|Ravar|OIKK
رفسنجان - 99562|99562|KERF|1524|30.383|55.933|Rafsanjan|OIKK
رفسنجان-فرودگاه - 88170|88170|OIKR|1605|30.304|56.046|Rafsanjan Airport|OIKK
زرند - 99549|99549|KEKZ|1670|30.8|56.57|Zarand|OIKK
سیرجان - 40851|40851|KEKI|1739|29.471|55.661|Sirjan|OIKK
سیرجان(فرودگاه) - 88175|88175|OIKY|1767|29.551|55.663|Sirjan Airport|OIKK
شهداد - 40843|40843|KEKH|482|30.41|57.68|Shahdad|OIKK
شهر بابک - 40849|40849|KEKS|1860|30.146|55.107|Shahr-e Babak|OIKK
لاله زار - 40852|40852|KEKT|2875|29.52|56.83|Lalehzar|OIKK
کرمان - 40841|40841|OIKK|1758|30.276|56.953|Kerman|OIKK
کهنوج - 40877|40877|OIKW|499|27.994|57.713|Kahnuj|OIKK
اسلام آباد غرب - 40779|40779|KEKL|1348|34.12|46.47|Eslamabad-e Gharb West|OICC
تازه آباد - 99428|99428|KEKV|1226|34.75|46.15|Tazehabad|OICC
جوانرود - 99427|99427|KEKJ|1375|34.76|46.5|Javanrud|OICC
روانسر - 40764|40764|KEKR|1380|34.71|46.65|Ravansar|OICC
سرآرود - 99621|99621|KEKD|1362|34.33|47.29|Seh Chek|OICC
سرپل ذهاب - 40765|40765|KEKP|545|34.45|45.86|Sarpol-e Zahab|OICC
سنقر - 99429|99429|KEKC|1700|34.78|47.58|Sonqor|OICC
سومار - 99430|99430|KEKU|297|33.88|45.65|Sumar|OICC
قصر شیرین - 99435|99435|KEKG|376|34.52|45.6|Qasr-e Shirin|OICC
هرسین - 99431|99431|KEKY|1546|34.26|47.55|Harsin|OICC
کرمانشاه - 40766|40766|OICC|1318|34.352|47.153|Kermanshah|OICC
کنگاور - 40771|40771|OIHQ|1468|34.5|47.98|Kangavar|OICC
گیلانغرب - 99454|99454|KEKE|816|34.13|45.93|Gilan-e Gharb West|OICC
امام زاده جعفر - 99565|99565|KOYE|668|30.301|50.985|Emamzadeh Ja`far|OISY
باشت - 99560|99560|KOYB|921|30.412222|51.075556|Basht|OISY
دهدشت - 40838|40838|KOYD|793|30.788|50.586|Dehdasht|OISY
دو گنبدان - 40835|40835|OIAH|726|30.346|50.819|Dogonbadan|OISY
سی سخت - 99555|99555|KOYS|2133|30.841|51.468|Sisakht|OISY
لیکک - 99552|99552|KOYL|760|30.956|50.106|Likak|OISY
یاسوج - 40836|40836|OISY|1816|30.699|51.555|Yasuj|OISY
اینچه برون - 99271|99271|GOGI|7|37.45|54.72|Incheh Borun|OING
بندر ترکمن - 99242|99242|GOGB|-20|36.91|54.05|Bandar-e Torkaman|OING
بندر گز - 99304|99304|GOGN|-19|36.767|53.95|Bandar-e Gaz|OING
علی آباد کتول - 99300|99300|GOGA|184|36.91|54.91|'Ali Abad-e Katul|OING
مراوه تپه - 40721|40721|MAST|450|37.802|55.943|Maraveh Tappeh|OING
مینودشت - 99237|99237|GOGM|223|37.37|55.63|Minudasht|OING
کلاله فرودگاه - 88113|88113|OINE|129|37.385|55.46|Kalaleh Airport|OING
گرگان - 40738|40738|OING|2|36.905|54.413|Gorgan|OING
هاشم آباد - 99241|99241|GOGH|13|36.85|54.267|Hashemabad|OING
گلوگاه - 99299|99299|MASG|-10|36.738|53.837|Galugah|OING
گنبد کاووس - 99240|99240|OINK|37|37.267|55.213|Gonbad-e Kavus|OING
آستارا - 40709|40709|GIRS|-21|38.365|48.855|Astara|OIGG
بندر انزلی - 40718|40718|GIRA|-24|37.48|49.458|Bandar-e Anzali|OIGG
تالش - 99249|99249|GIRT|7|37.839|48.897|Tul Gilan|OIGG
جیرنده - 40805|40805|GIRJ|1581|36.708|49.802|Jirandeh|OIGG
دیلمان - 99302|99302|GIRD|1448|36.886|49.91|Deylaman|OIGG
رشت - 40719|40719|OIGG|-9|37.323|49.624|Rasht|OIGG
رشت کشاورزی - 99272|99272|GIRR|25|37.203|49.645|Rasht Agricultural Station|OIGG
رودبار - 99317|99317|GIRB|205|36.817|49.421|Pa'in-e Bazar-e Rudbar|OIGG
رودسر - 99282|99282|GIRU|-22|37.125|50.325|Rudsar|OIGG
لاهیجان - 99276|99276|GIRL|34|37.194|50.016|Lahijan|OIGG
منجیل - 40720|40720|GIRM|338|36.729|49.41|Manjil|OIGG
کیاشهر - 99268|99268|GIRK|-22|37.417|49.883|Kiashahr|OIGG
ازنا - 99445|99445|LOKZ|1872|33.447|49.408|Azna|OICK
الشتر - 40776|40776|LOKT|1567|33.824|48.245|Aleshtar|OICK
الیگودرز - 40783|40783|LOKI|2022|33.408|49.703|Aligudarz|OICK
بروجرد - 40774|40774|OICJ|1629|33.915|48.758|Borujerd|OICK
خرم آباد - 40782|40782|OICK|1154|33.438|48.283|Khorramabad|OICK
درود - 99444|99444|LOKU|1522|33.524|49.004|Dorud|OICK
رومشکان - 99474|99474|LORO|1089|33.287|47.505|Chaqabol|OICK
سپید دشت - 99501|99501|LOKP|1021|33.217|48.884|Sepid Dasht|OICK
سیلاخور - 99468|99468|LOKS|1497|33.735|48.869|Hajjiabad-e Yarahmadi|OICK
شول آباد - 99502|99502|LOKO|1673|33.185|49.192|Shulabad|OICK
نور آباد - 40773|40773|LONO|1859|34.042|48.004|Nurabad|OICK
پلدختر - 40786|40786|LOKD|714|33.155|47.719|Poldokhtar|OICK
کوهدشت - 99438|99438|LOKK|1198|33.524|47.648|Kuhdasht|OICK
آلاشت - 99361|99361|MASL|1805|36.071|52.843|Alasht|MASA
آمل - 99309|99309|MASM|24|36.479|52.468|Amol|MASA
ایزد شهر - 99308|99308|MAIZ|-26|36.609|52.16|Shahr|MASA
بابلسر - 40736|40736|OINB|-21|36.699|52.643|Babolsar|MASA
بلده - 99357|99357|MASD|2120|36.198|51.801|Baladeh|MASA
بندر امیرآباد - 99306|99306|MASB|-20|36.856|53.386|Amirabad|MASA
رامسر - 40732|40732|OINR|-20|36.905|50.684|Ramsar|MASA
رینه - 99340|99340|MASR|2130|35.879|52.154|Rineh|MASA
ساری - 40759|40759|MASA|23|36.536|52.998|Sari|MASA
فرودگاه دشت ناز - 40788|40788|OINZ|17|36.64|53.195|Dasht Airport|MASA
سیاه بیشه - 40735|40735|MASS|1855|36.231|51.303|Siah Bisheh|MASA
قراخیل - 40737|40737|MASH|15|36.487|52.108|Qara Kheyl|MASA
نوشهر - 40734|40734|OINN|-21|36.661|51.466|Nowshahr|MASA
پل سفید - 99360|99360|MASP|610|36.104|53.062|Pol-e Sefid|MASA
کجور - 99348|99348|MASO|1550|36.39|51.729|Kojur|MASA
کیاسر - 40760|40760|MASK|1294|36.248|53.546|Kiasar|MASA
آشتیان - 99410|99410|MAAI|2097|34.519|50.012|Ashtian|MAAA
اراک - 40769|40769|MAAA|1703|34.07|49.78|Arak|MAAA
اراک-فرودگاه - 88132|88132|OIHR|1662|34.133|49.84|Arak Airport|MAAA
تفرش - 99409|99409|MAAT|1980|34.684|50.037|Tafresh|MAAA
خمین - 99443|99443|MAAK|1835|33.62|50.07|Khomeyn|MAAA
خنداب - 99439|99439|MAAH|1739|34.41|49.18|Khondab|MAAA
دلیجان - 99461|99461|MAAD|1524|33.98|50.69|Delijan|MAAA
زرندیه - 99398|99398|MAAZ|1286|35.3|50.47|Akbarabad|MAAA
ساوه - 99372|99372|OIIV|1112|35.08|50.37|Saveh|MAAA
شازند - 99441|99441|MAAS|1913|33.94|49.41|Shazand|MAAA
غرق آباد - 99412|99412|MAAG|1590|35.11|49.83|Gharqabad|MAAA
فراهان - 99424|99424|MAAF|1784|34.497|49.693|Farmahin|MAAA
محلات - 40891|40891|MAAM|1657|33.89|50.48|Mahallat|MAAA
کمیجان - 99432|99432|MAAO|1741|34.71|49.31|Komijan|MAAA
بستک - 99666|99666|HOBB|382|27.208|54.36|Bastak|OIKB
بندر خمیر - 99674|99674|HOBK|27|26.952|55.571|Bandar-e Khamir|OIKB
بندر عباس - 40875|40875|OIKB|10|27.215|56.373|Bandar Abbas|OIKB
بندر لنگه - 40883|40883|OIBL|19|26.528|54.828|Bandar Lengeh|OIKB
جاسک - 40893|40893|OIZJ|5|25.638|57.77|Jask|OIKB
جزیره ابوموسی - 40890|40890|OIBA|7|25.874|55.013|Abu Musa Island|OIKB
جزیره سیری - 40889|40889|OIBS|4|25.898|54.551|Siri Island|OIKB
جزیره قشم - 40880|40880|OIKQ|6|26.752|55.891|Qeshm Island|OIKB
جزیره لاوان - 40881|40881|OIBV|22|26.809|53.349|Lavan Island|OIKB
جزیره کیش - 40882|40882|OIBK|30|26.522|53.982|Kish Island|OIKB
حاجی آباد-هرمزگان - 40863|40863|HOBH|932|28.312|55.911|Deh-e Hajji|OIKB
رودان - 99656|99656|HOBR|220|27.459|57.186|Rudan|OIKB
سردشت بشاگرد - 99680|99680|HOBS|737|26.45|57.88|Sardasht|OIKB
قشم-ساحلی - 99675|99675|HOBQ|13|26.947|56.281|Qeshm Coastal Station|OIKB
میناب - 40876|40876|OIKO|30|27.107|57.089|Minab|OIKB
پارسیان - 99665|99665|HOBG|59|27.217|53.043|Tazian-e Pa'in|OIKB
اسدآباد - 99422|99422|HAHA|1552|34.767|48.117|Asadabad|OIHH
اکباتان - 99420|99420|HAHE|1729|34.878662|48.534452|Ekbatan|OIHH
تویسرکان - 40886|40886|HAHT|1783|34.55|48.43|Tuyserkan|OIHH
رزن - 99385|99385|HAHR|1805|35.35|49.02|Razan|OIHH
فامنین - 99387|99387|HAHF|1616|35.12|48.98|Famenin|OIHH
قهاوند - 99388|99388|HAHG|1645|34.85|48.98|Qahavand|OIHH
ملایر - 40775|40775|OIHM|1725|34.28|48.82|Malayer|OIHH
نهاوند - 99384|99384|HAHN|1658|34.15|48.4|Nahavand|OIHH
همدان-فرودگاه - 40768|40768|OIHH|1741|34.86|48.54|Hamedan Airport|OIHH
گل تپه - 99380|99380|HAHO|2106|35.223433|48.198856|Gol Tappeh|OIHH
بافق - 40820|40820|YAYB|991|31.629|55.421|Bafq|OIYY
بهاباد - 99522|99522|YAYP|1436|31.841|56.046|Bahabad|OIYY
رباط پشت بادام - 40790|40790|OIYR|1188|33.012|55.558|Robat-e Posht-e Badam|OIYY
عقدا - 40804|40804|YAYA|1150|32.445|53.642|Aqda|OIYY
مروست - 40840|40840|YAYM|1547|30.463|54.211|Marvast|OIYY
مهریز - 99528|99528|OIYM|1487|31.593|54.437|Mahriz|OIYY
میبد - 99511|99511|YAYD|1108|32.21|53.98|Meybod|OIYY
هرات - 99574|99574|YAYH|1632|30.02|54.38|Herat|OIYY
گاریز - 40816|40816|YAYG|1985|31.311|54.097|Hasanabad|OIYY
یزد - 40821|40821|OIYY|1237|31.9|54.28|Yazd|OIYY
بندر دیر - 40872|40872|BUBD|4|27.83|51.93|Bandar-e Deyr|OIYY
کهریز - 99246|99246|AZUK|1336|37.52|44.57|Kahriz|OIYY
"""
}
