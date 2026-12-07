package com.theprobyte.clock

import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * The world clock's cities, bundled (nothing is looked up online): a name, its country, its time zone and
 * where it is (for day or night). [id] is what Settings keeps.
 */
object Cities {
    class City(val id: String, val name: String, val country: String, val zone: String, val lat: Double, val lon: Double, val region: String = "") {
        /** "Indiana, United States", or just the country. */
        val where get() = if (region.isEmpty()) country else "$region, $country"
    }

    private fun c(name: String, country: String, zone: String, lat: Double, lon: Double, region: String = "") =
        City(Words.fold(name).replace(' ', '-') + "-" + Words.fold(country).take(3), name, country, zone, lat, lon, region)

    private const val US = "United States"

    val ALL: List<City> = listOf(
        c("London", "United Kingdom", "Europe/London", 51.51, -0.13),
        c("Edinburgh", "United Kingdom", "Europe/London", 55.95, -3.19),
        c("Manchester", "United Kingdom", "Europe/London", 53.48, -2.24),
        c("Dublin", "Ireland", "Europe/Dublin", 53.35, -6.26),
        c("Reykjavík", "Iceland", "Atlantic/Reykjavik", 64.15, -21.94),
        c("Lisbon", "Portugal", "Europe/Lisbon", 38.72, -9.14),
        c("Madrid", "Spain", "Europe/Madrid", 40.42, -3.70),
        c("Barcelona", "Spain", "Europe/Madrid", 41.39, 2.17),
        c("Paris", "France", "Europe/Paris", 48.86, 2.35),
        c("Brussels", "Belgium", "Europe/Brussels", 50.85, 4.35),
        c("Amsterdam", "Netherlands", "Europe/Amsterdam", 52.37, 4.90),
        c("Berlin", "Germany", "Europe/Berlin", 52.52, 13.40),
        c("Munich", "Germany", "Europe/Berlin", 48.14, 11.58),
        c("Zurich", "Switzerland", "Europe/Zurich", 47.38, 8.54),
        c("Geneva", "Switzerland", "Europe/Zurich", 46.20, 6.14),
        c("Vienna", "Austria", "Europe/Vienna", 48.21, 16.37),
        c("Prague", "Czechia", "Europe/Prague", 50.08, 14.44),
        c("Copenhagen", "Denmark", "Europe/Copenhagen", 55.68, 12.57),
        c("Oslo", "Norway", "Europe/Oslo", 59.91, 10.75),
        c("Stockholm", "Sweden", "Europe/Stockholm", 59.33, 18.07),
        c("Helsinki", "Finland", "Europe/Helsinki", 60.17, 24.94),
        c("Warsaw", "Poland", "Europe/Warsaw", 52.23, 21.01),
        c("Rome", "Italy", "Europe/Rome", 41.90, 12.50),
        c("Milan", "Italy", "Europe/Rome", 45.46, 9.19),
        c("Athens", "Greece", "Europe/Athens", 37.98, 23.73),
        c("Istanbul", "Türkiye", "Europe/Istanbul", 41.01, 28.98),
        c("Kyiv", "Ukraine", "Europe/Kyiv", 50.45, 30.52),
        c("Bucharest", "Romania", "Europe/Bucharest", 44.43, 26.10),
        c("Budapest", "Hungary", "Europe/Budapest", 47.50, 19.04),
        c("Moscow", "Russia", "Europe/Moscow", 55.76, 37.62),
        c("Cairo", "Egypt", "Africa/Cairo", 30.04, 31.24),
        c("Lagos", "Nigeria", "Africa/Lagos", 6.52, 3.38),
        c("Accra", "Ghana", "Africa/Accra", 5.60, -0.19),
        c("Nairobi", "Kenya", "Africa/Nairobi", -1.29, 36.82),
        c("Addis Ababa", "Ethiopia", "Africa/Addis_Ababa", 9.03, 38.74),
        c("Johannesburg", "South Africa", "Africa/Johannesburg", -26.20, 28.05),
        c("Cape Town", "South Africa", "Africa/Johannesburg", -33.92, 18.42),
        c("Casablanca", "Morocco", "Africa/Casablanca", 33.57, -7.59),
        c("Tunis", "Tunisia", "Africa/Tunis", 36.81, 10.18),
        c("Dubai", "United Arab Emirates", "Asia/Dubai", 25.20, 55.27),
        c("Abu Dhabi", "United Arab Emirates", "Asia/Dubai", 24.45, 54.38),
        c("Doha", "Qatar", "Asia/Qatar", 25.29, 51.53),
        c("Riyadh", "Saudi Arabia", "Asia/Riyadh", 24.71, 46.68),
        c("Tel Aviv", "Israel", "Asia/Jerusalem", 32.09, 34.78),
        c("Beirut", "Lebanon", "Asia/Beirut", 33.89, 35.50),
        c("Tehran", "Iran", "Asia/Tehran", 35.69, 51.39),
        c("Karachi", "Pakistan", "Asia/Karachi", 24.86, 67.01),
        c("Lahore", "Pakistan", "Asia/Karachi", 31.55, 74.34),
        c("Delhi", "India", "Asia/Kolkata", 28.61, 77.21),
        c("Mumbai", "India", "Asia/Kolkata", 19.08, 72.88),
        c("Bengaluru", "India", "Asia/Kolkata", 12.97, 77.59),
        c("Kolkata", "India", "Asia/Kolkata", 22.57, 88.36),
        c("Kathmandu", "Nepal", "Asia/Kathmandu", 27.72, 85.32),
        c("Colombo", "Sri Lanka", "Asia/Colombo", 6.93, 79.86),
        c("Dhaka", "Bangladesh", "Asia/Dhaka", 23.81, 90.41),
        c("Bangkok", "Thailand", "Asia/Bangkok", 13.76, 100.50),
        c("Hanoi", "Vietnam", "Asia/Bangkok", 21.03, 105.85),
        c("Ho Chi Minh City", "Vietnam", "Asia/Ho_Chi_Minh", 10.82, 106.63),
        c("Kuala Lumpur", "Malaysia", "Asia/Kuala_Lumpur", 3.14, 101.69),
        c("Singapore", "Singapore", "Asia/Singapore", 1.35, 103.82),
        c("Jakarta", "Indonesia", "Asia/Jakarta", -6.21, 106.85),
        c("Bali", "Indonesia", "Asia/Makassar", -8.65, 115.22),
        c("Manila", "Philippines", "Asia/Manila", 14.60, 120.98),
        c("Hong Kong", "China", "Asia/Hong_Kong", 22.32, 114.17),
        c("Shanghai", "China", "Asia/Shanghai", 31.23, 121.47),
        c("Beijing", "China", "Asia/Shanghai", 39.90, 116.41),
        c("Shenzhen", "China", "Asia/Shanghai", 22.54, 114.06),
        c("Taipei", "Taiwan", "Asia/Taipei", 25.03, 121.57),
        c("Seoul", "South Korea", "Asia/Seoul", 37.57, 126.98),
        c("Tokyo", "Japan", "Asia/Tokyo", 35.68, 139.69),
        c("Osaka", "Japan", "Asia/Tokyo", 34.69, 135.50),
        c("Perth", "Australia", "Australia/Perth", -31.95, 115.86),
        c("Adelaide", "Australia", "Australia/Adelaide", -34.93, 138.60),
        c("Darwin", "Australia", "Australia/Darwin", -12.46, 130.84),
        c("Brisbane", "Australia", "Australia/Brisbane", -27.47, 153.03),
        c("Sydney", "Australia", "Australia/Sydney", -33.87, 151.21),
        c("Melbourne", "Australia", "Australia/Melbourne", -37.81, 144.96),
        c("Auckland", "New Zealand", "Pacific/Auckland", -36.85, 174.76),
        c("Wellington", "New Zealand", "Pacific/Auckland", -41.29, 174.78),
        c("Fiji", "Fiji", "Pacific/Fiji", -18.14, 178.44),
        c("Honolulu", "United States", "Pacific/Honolulu", 21.31, -157.86),
        c("Anchorage", "United States", "America/Anchorage", 61.22, -149.90),
        c("Vancouver", "Canada", "America/Vancouver", 49.28, -123.12),
        c("Seattle", "United States", "America/Los_Angeles", 47.61, -122.33),
        c("San Francisco", "United States", "America/Los_Angeles", 37.77, -122.42, "California"),
        c("Los Angeles", "United States", "America/Los_Angeles", 34.05, -118.24, "California"),
        c("Las Vegas", "United States", "America/Los_Angeles", 36.17, -115.14),
        c("Phoenix", "United States", "America/Phoenix", 33.45, -112.07),
        c("Denver", "United States", "America/Denver", 39.74, -104.99),
        c("Calgary", "Canada", "America/Edmonton", 51.05, -114.07),
        c("Mexico City", "Mexico", "America/Mexico_City", 19.43, -99.13),
        c("Dallas", "United States", "America/Chicago", 32.78, -96.80),
        c("Houston", "United States", "America/Chicago", 29.76, -95.37),
        c("Chicago", "United States", "America/Chicago", 41.88, -87.63),
        c("Winnipeg", "Canada", "America/Winnipeg", 49.90, -97.14),
        c("Atlanta", "United States", "America/New_York", 33.75, -84.39),
        c("Miami", "United States", "America/New_York", 25.76, -80.19),
        c("Washington", "United States", "America/New_York", 38.91, -77.04),
        c("New York", "United States", "America/New_York", 40.71, -74.01),
        c("Boston", "United States", "America/New_York", 42.36, -71.06),
        c("Toronto", "Canada", "America/Toronto", 43.65, -79.38),
        c("Montreal", "Canada", "America/Toronto", 45.50, -73.57),
        c("Halifax", "Canada", "America/Halifax", 44.65, -63.58),
        c("St. John's", "Canada", "America/St_Johns", 47.56, -52.71),
        c("Havana", "Cuba", "America/Havana", 23.11, -82.37),
        c("Kingston", "Jamaica", "America/Jamaica", 18.02, -76.80),
        c("Port of Spain", "Trinidad and Tobago", "America/Port_of_Spain", 10.66, -61.51),
        c("Bogotá", "Colombia", "America/Bogota", 4.71, -74.07),
        c("Lima", "Peru", "America/Lima", -12.05, -77.04),
        c("Caracas", "Venezuela", "America/Caracas", 10.48, -66.90),
        c("Santiago", "Chile", "America/Santiago", -33.45, -70.67),
        c("Buenos Aires", "Argentina", "America/Argentina/Buenos_Aires", -34.60, -58.38),
        c("São Paulo", "Brazil", "America/Sao_Paulo", -23.55, -46.63),
        c("Rio de Janeiro", "Brazil", "America/Sao_Paulo", -22.91, -43.17),
        c("Montevideo", "Uruguay", "America/Montevideo", -34.90, -56.16),
        // More of the United States (with their states, so "Indiana" finds them), Canada and the world.
        c("Indianapolis", US, "America/Indiana/Indianapolis", 39.77, -86.16, "Indiana"),
        c("Fort Wayne", US, "America/Indiana/Indianapolis", 41.08, -85.14, "Indiana"),
        c("Bloomington", US, "America/Indiana/Indianapolis", 39.17, -86.53, "Indiana"),
        c("South Bend", US, "America/Indiana/Indianapolis", 41.68, -86.25, "Indiana"),
        c("Lafayette", US, "America/Indiana/Indianapolis", 40.42, -86.88, "Indiana"),
        c("Evansville", US, "America/Chicago", 37.97, -87.56, "Indiana"),
        c("Louisville", US, "America/Kentucky/Louisville", 38.25, -85.76, "Kentucky"),
        c("Cincinnati", US, "America/New_York", 39.10, -84.51, "Ohio"),
        c("Columbus", US, "America/New_York", 39.96, -83.00, "Ohio"),
        c("Cleveland", US, "America/New_York", 41.50, -81.69, "Ohio"),
        c("Detroit", US, "America/Detroit", 42.33, -83.05, "Michigan"),
        c("Grand Rapids", US, "America/Detroit", 42.96, -85.67, "Michigan"),
        c("Pittsburgh", US, "America/New_York", 40.44, -80.00, "Pennsylvania"),
        c("Philadelphia", US, "America/New_York", 39.95, -75.17, "Pennsylvania"),
        c("Baltimore", US, "America/New_York", 39.29, -76.61, "Maryland"),
        c("Charlotte", US, "America/New_York", 35.23, -80.84, "North Carolina"),
        c("Raleigh", US, "America/New_York", 35.78, -78.64, "North Carolina"),
        c("Orlando", US, "America/New_York", 28.54, -81.38, "Florida"),
        c("Tampa", US, "America/New_York", 27.95, -82.46, "Florida"),
        c("Nashville", US, "America/Chicago", 36.16, -86.78, "Tennessee"),
        c("Memphis", US, "America/Chicago", 35.15, -90.05, "Tennessee"),
        c("St. Louis", US, "America/Chicago", 38.63, -90.20, "Missouri"),
        c("Kansas City", US, "America/Chicago", 39.10, -94.58, "Missouri"),
        c("Milwaukee", US, "America/Chicago", 43.04, -87.91, "Wisconsin"),
        c("Madison", US, "America/Chicago", 43.07, -89.40, "Wisconsin"),
        c("Minneapolis", US, "America/Chicago", 44.98, -93.27, "Minnesota"),
        c("Omaha", US, "America/Chicago", 41.26, -95.93, "Nebraska"),
        c("Oklahoma City", US, "America/Chicago", 35.47, -97.52, "Oklahoma"),
        c("New Orleans", US, "America/Chicago", 29.95, -90.07, "Louisiana"),
        c("Austin", US, "America/Chicago", 30.27, -97.74, "Texas"),
        c("San Antonio", US, "America/Chicago", 29.42, -98.49, "Texas"),
        c("Albuquerque", US, "America/Denver", 35.08, -106.65, "New Mexico"),
        c("Salt Lake City", US, "America/Denver", 40.76, -111.89, "Utah"),
        c("Boise", US, "America/Boise", 43.62, -116.20, "Idaho"),
        c("Portland", US, "America/Los_Angeles", 45.52, -122.68, "Oregon"),
        c("San Diego", US, "America/Los_Angeles", 32.72, -117.16, "California"),
        c("Sacramento", US, "America/Los_Angeles", 38.58, -121.49, "California"),
        c("Fresno", US, "America/Los_Angeles", 36.74, -119.79, "California"),
        c("San Juan", "Puerto Rico", "America/Puerto_Rico", 18.47, -66.11),
        c("Ottawa", "Canada", "America/Toronto", 45.42, -75.70, "Ontario"),
        c("Quebec City", "Canada", "America/Toronto", 46.81, -71.21, "Quebec"),
        c("Edmonton", "Canada", "America/Edmonton", 53.55, -113.49, "Alberta"),
        c("Victoria", "Canada", "America/Vancouver", 48.43, -123.37, "British Columbia"),
        c("Guadalajara", "Mexico", "America/Mexico_City", 20.66, -103.35),
        c("Cancún", "Mexico", "America/Cancun", 21.16, -86.85),
        c("Panama City", "Panama", "America/Panama", 8.98, -79.52),
        c("Medellín", "Colombia", "America/Bogota", 6.24, -75.58),
        c("Quito", "Ecuador", "America/Guayaquil", -0.18, -78.47),
        c("Porto", "Portugal", "Europe/Lisbon", 41.16, -8.63),
        c("Seville", "Spain", "Europe/Madrid", 37.39, -5.98),
        c("Lyon", "France", "Europe/Paris", 45.76, 4.84),
        c("Nice", "France", "Europe/Paris", 43.70, 7.27),
        c("Hamburg", "Germany", "Europe/Berlin", 53.55, 9.99),
        c("Frankfurt", "Germany", "Europe/Berlin", 50.11, 8.68),
        c("Florence", "Italy", "Europe/Rome", 43.77, 11.26),
        c("Venice", "Italy", "Europe/Rome", 45.44, 12.32),
        c("Naples", "Italy", "Europe/Rome", 40.85, 14.27),
        c("Kraków", "Poland", "Europe/Warsaw", 50.06, 19.94),
        c("Belgrade", "Serbia", "Europe/Belgrade", 44.79, 20.45),
        c("Sofia", "Bulgaria", "Europe/Sofia", 42.70, 23.32),
        c("Marrakesh", "Morocco", "Africa/Casablanca", 31.63, -7.98),
        c("Chennai", "India", "Asia/Kolkata", 13.08, 80.27),
        c("Hyderabad", "India", "Asia/Kolkata", 17.39, 78.49),
        c("Guangzhou", "China", "Asia/Shanghai", 23.13, 113.26),
        c("Chengdu", "China", "Asia/Shanghai", 30.57, 104.07),
        c("Kyoto", "Japan", "Asia/Tokyo", 35.01, 135.77),
        c("Busan", "South Korea", "Asia/Seoul", 35.18, 129.08),
    )

    fun byId(id: String): City? = ALL.firstOrNull { it.id == id }

    /** Forgiving search by name, country or zone (accents and case aside); names that start with it first. */
    fun find(q: String): List<City> {
        val f = Words.fold(q)
        if (f.isEmpty()) return ALL.sortedBy { it.name }
        return ALL.filter { c -> Words.fold(c.name + " " + c.region + " " + c.country + " " + c.zone.replace('_', ' ').replace('/', ' ')).contains(f) }
            .sortedWith(compareBy({ !Words.fold(it.name).startsWith(f) }, { it.name }))
    }

    /**
     * Your city, as you picked it (Settings › Days and hours › Your city), while the phone's clock is on its
     * time (away somewhere else, it's [here] again); otherwise the city of the phone's time zone.
     */
    fun home(ctx: android.content.Context, zone: ZoneId = ZoneId.systemDefault(), ms: Long = System.currentTimeMillis()): City {
        val picked = byId(ChimeApp.prefs(ctx).homeCity)
        if (picked != null && sameClock(ZoneId.of(picked.zone), zone, ms)) return picked
        return here(zone, ms)
    }

    /** Whether two zones show the same time at [ms] (and a day either side, so a clock change apart doesn't count). */
    fun sameClock(a: ZoneId, b: ZoneId, ms: Long): Boolean {
        if (a == b) return true
        val day = 24 * 3600_000L
        return listOf(ms - day * 120, ms, ms + day * 120).all {
            val i = Instant.ofEpochMilli(it)
            a.rules.getOffset(i) == b.rules.getOffset(i)
        }
    }

    /**
     * Where the phone is, near enough for the sun: a bundled city in the phone's time zone (the one the zone
     * is named after first), or, for a zone with none, a place on its offset's meridian. Nothing is asked for.
     */
    fun here(zone: ZoneId, ms: Long = System.currentTimeMillis()): City {
        val id = zone.id
        val last = Words.fold(id.substringAfterLast('/').replace('_', ' '))
        val same = ALL.filter { it.zone == id }
        same.firstOrNull { Words.fold(it.name) == last }?.let { return it }
        same.firstOrNull()?.let { return it }
        val off = zone.rules.getStandardOffset(Instant.ofEpochMilli(ms)).totalSeconds / 3600.0
        return City("here", id.substringAfterLast('/').replace('_', ' '), "", id, 40.0, off * 15.0)
    }

    /**
     * Sunrise and sunset on [date] at [lat], [lon], in minutes after that day's midnight in [zone]
     * (NOAA's way, to a minute or two). Null where the sun doesn't rise or set that day (far north or south).
     */
    fun sunTimes(date: java.time.LocalDate, lat: Double, lon: Double, zone: ZoneId): Pair<Int, Int>? {
        val noon = date.atTime(12, 0).atZone(zone)
        val g = 2 * PI / 365 * (date.dayOfYear - 1)
        val eq = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
            0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val la = Math.toRadians(lat)
        val x = cos(Math.toRadians(90.833)) / (cos(la) * cos(decl)) - kotlin.math.tan(la) * kotlin.math.tan(decl)
        if (x > 1.0 || x < -1.0) return null
        val ha = Math.toDegrees(acos(x))
        val offset = noon.offset.totalSeconds / 60.0
        val rise = 720 - 4 * (lon + ha) - eq + offset
        val set = 720 - 4 * (lon - ha) - eq + offset
        return Math.round(rise).toInt() to Math.round(set).toInt()
    }

    /** The sun's height above the horizon in degrees, at [ms] over [lat], [lon] (NOAA's way, near enough for day or night). */
    fun sunHeight(ms: Long, lat: Double, lon: Double): Double {
        val t = Instant.ofEpochMilli(ms).atZone(ZoneId.of("UTC"))
        val doy = t.dayOfYear
        val hours = t.hour + t.minute / 60.0 + t.second / 3600.0
        val g = 2 * PI / 365 * (doy - 1 + (hours - 12) / 24)
        val eq = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
            0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val trueMin = hours * 60 + eq + 4 * lon
        val ha = Math.toRadians(trueMin / 4 - 180)
        val la = Math.toRadians(lat)
        val cz = (sin(la) * sin(decl) + cos(la) * cos(decl) * cos(ha)).coerceIn(-1.0, 1.0)
        return 90 - Math.toDegrees(acos(cz))
    }

    /** Day, dusk (or dawn) or night where [c] is, at [ms]. */
    enum class Light { DAY, DUSK, NIGHT }

    fun light(c: City, ms: Long): Light {
        val h = sunHeight(ms, c.lat, c.lon)
        return when {
            h > -0.833 -> Light.DAY
            h > -6 -> Light.DUSK
            else -> Light.NIGHT
        }
    }

    /** How far apart two places' clocks are, in words: "same time", "5 h ahead", "3 h 30 min behind". */
    fun apart(ms: Long, there: ZoneId, here: ZoneId): String {
        val i = Instant.ofEpochMilli(ms)
        val diff = there.rules.getOffset(i).totalSeconds - here.rules.getOffset(i).totalSeconds
        if (diff == 0) return "Same time"
        val m = kotlin.math.abs(diff) / 60
        val words = if (m % 60 == 0) "${m / 60} h" else if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
        return words + if (diff > 0) " ahead" else " behind"
    }
}
