package io.github.syedtahseen.geohook.utils

import java.util.Locale

/**
 * Turns a search such as "pharmacy near me" into an OpenStreetMap tag filter, in the spirit of
 * Vela's QueryIntent. English only; anything that is not a known category goes to Photon as before.
 */
object PlaceCategories {
    data class Category(val label: String, val filters: List<String>)

    private val NEAR = Regex(
        "\\b(near me|nearby|near here|around me|around here|close by|closest|nearest|open now)\\b"
    )
    private val FILLER = Regex("^(find|show|search|the|a|an|some|best)\\s+")

    private fun c(label: String, vararg filters: String) = Category(label, filters.toList())

    private val TABLE: Map<String, Category> = buildMap<String, Category> {
        fun add(cat: Category, vararg words: String) = words.forEach { put(it, cat) }
        add(c("Cafe", "[amenity=cafe]"), "cafe", "coffee", "coffee shop", "coffeeshop")
        add(c("Restaurant", "[amenity=restaurant]"), "restaurant", "food", "dinner", "lunch")
        add(c("Fast food", "[amenity=fast_food]"), "fast food", "burger", "pizza")
        add(c("Bar", "[amenity~\"^(bar|pub)\$\"]"), "bar", "pub", "drinks")
        add(c("Pharmacy", "[amenity=pharmacy]"), "pharmacy", "pharmacies", "drugstore", "chemist")
        add(c("Hospital", "[amenity=hospital]"), "hospital", "emergency room", "er")
        add(c("Clinic", "[amenity~\"^(clinic|doctors)\$\"]"), "clinic", "doctor")
        add(c("ATM", "[amenity=atm]"), "atm", "cash machine")
        add(c("Bank", "[amenity=bank]"), "bank")
        add(c("Gas station", "[amenity=fuel]"), "gas", "gas station", "fuel", "petrol", "petrol station")
        add(c("Supermarket", "[shop=supermarket]"), "supermarket", "grocery", "groceries", "grocery store")
        add(c("Convenience store", "[shop=convenience]"), "convenience store", "convenience")
        add(c("Bakery", "[shop=bakery]"), "bakery")
        add(c("Mall", "[shop=mall]"), "mall", "shopping mall")
        add(c("Hotel", "[tourism=hotel]"), "hotel", "hotels")
        add(c("Parking", "[amenity=parking]"), "parking", "car park")
        add(c("Park", "[leisure=park]"), "park", "parks")
        add(c("Gym", "[leisure=fitness_centre]"), "gym", "fitness")
        add(c("Cinema", "[amenity=cinema]"), "cinema", "movie theater", "movie theatre")
        add(c("School", "[amenity=school]"), "school")
        add(c("Library", "[amenity=library]"), "library")
        add(c("Police", "[amenity=police]"), "police", "police station")
        add(c("Post office", "[amenity=post_office]"), "post office")
        add(c("EV charger", "[amenity=charging_station]"), "ev charger", "ev charging", "charging station")
        add(c("Bus stop", "[highway=bus_stop]"), "bus stop")
        add(c("Museum", "[tourism=museum]"), "museum")
        add(c("Toilets", "[amenity=toilets]"), "toilet", "toilets", "restroom", "bathroom")
    }

    fun match(query: String): Category? {
        var q = query.lowercase(Locale.ROOT).replace(NEAR, " ").replace(Regex("\\s+"), " ").trim()
        q = q.replace(FILLER, "").trim()
        if (q.isEmpty()) return null
        val candidates = listOf(
            q,
            q.removeSuffix("s"),
            q.removeSuffix("es"),
            if (q.endsWith("ies")) q.removeSuffix("ies") + "y" else q,
        )
        return candidates.firstNotNullOfOrNull { TABLE[it] }
    }
}
