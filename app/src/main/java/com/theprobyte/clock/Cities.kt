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
    class City(val id: String, val name: String, val country: String, val zone: String, val lat: Double, val lon: Double)

    private fun c(name: String, country: String, zone: String, lat: Double, lon: Double) =
        City(Words.fold(name).replace(' ', '-') + "-" + Words.fold(country).take(3), name, country, zone, lat, lon)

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
        c("San Francisco", "United States", "America/Los_Angeles", 37.77, -122.42),
        c("Los Angeles", "United States", "America/Los_Angeles", 34.05, -118.24),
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
    )

    fun byId(id: String): City? = ALL.firstOrNull { it.id == id }

    /** Forgiving search by name, country or zone (accents and case aside); names that start with it first. */
    fun find(q: String): List<City> {
        val f = Words.fold(q)
        if (f.isEmpty()) return ALL.sortedBy { it.name }
        return ALL.filter { c -> Words.fold(c.name + " " + c.country + " " + c.zone.replace('_', ' ').replace('/', ' ')).contains(f) }
            .sortedWith(compareBy({ !Words.fold(it.name).startsWith(f) }, { it.name }))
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
