package io.github.syedtahseen.geohook.ui

import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer

/**
 * Repaints OpenFreeMap's Liberty style with the Google Maps colours, light or night. The colours
 * come from Vela Maps (GPL-3.0, `VelaMapView.applyLight` / `applyDark`), which sampled them from
 * the Google Maps app. Only colours, building zooms and clutter hiding are ported.
 *
 * Intentionally NOT ported from Vela (GeoHook does not add these layers to the style, so painting
 * them would be a no-op today, but would silently break if the layers were added later):
 *  - `vela-wetland`, `vela-plaza`, `vela-commercial`, `vela-pitch` — custom fill twins
 *  - `vela-trails`, `vela-bikeroutes` — custom line overlays
 *  - Hillshade tuning (`hillshadeExaggeration`, shadow/highlight colours per theme)
 *  - Road widening, POI icons, transit overlays
 * If any of these layers are ever added to GeoHook's style, add matching paint calls here.
 */
object GoogleLook {
    private class Dark(
        val land: String, val water: String, val green: String, val pitch: String,
        val minor: String, val service: String, val major: String, val motorway: String,
        val building: String, val buildingLine: String, val other: String, val commercial: String,
        val label: String, val halo: String,
    )

    private val NIGHT = Dark(
        land = "#162640", water = "#000d2a", green = "#0d3847", pitch = "#0d4956",
        minor = "#3d5a77", service = "#2a4056", major = "#476789", motorway = "#476789",
        building = "#1c3b69", buildingLine = "#2e3d6d", other = "#2a3546", commercial = "#1c2638",
        label = "#c3cad6", halo = "#1a2230",
    )

    private val MOTORWAY = listOf("road_motorway", "road_motorway_link", "bridge_motorway", "bridge_motorway_link")
    private val MAJOR = listOf("road_trunk_primary", "bridge_trunk_primary")
    private val STREET = listOf(
        "road_secondary_tertiary", "bridge_secondary_tertiary", "road_minor", "road_link",
        "bridge_street", "bridge_link",
    )
    private val SERVICE = listOf("road_service_track", "bridge_service_track")
    private val CASINGS = listOf(
        "road_motorway_casing", "road_motorway_link_casing", "bridge_motorway_casing", "bridge_motorway_link_casing",
        "road_trunk_primary_casing", "bridge_trunk_primary_casing",
        "road_secondary_tertiary_casing", "bridge_secondary_tertiary_casing",
        "road_minor_casing", "road_link_casing", "road_service_track_casing",
        "bridge_street_casing", "bridge_link_casing", "bridge_service_track_casing",
    )
    private val GREENS = setOf("park", "landcover_grass", "landcover_wood", "landuse_pitch", "landuse_track")
    private val ROAD_NAMES = listOf("highway-name-path", "highway-name-minor", "highway-name-major")

    // Liberty draws these as dashes or hatching that Google does not.
    private val CLUTTER = listOf(
        "road_path_pedestrian", "bridge_path_pedestrian", "bridge_path_pedestrian_casing", "tunnel_path_pedestrian",
        "park_outline",
        "road_major_rail_hatching", "road_transit_rail_hatching",
        "bridge_major_rail_hatching", "bridge_transit_rail_hatching",
        "tunnel_major_rail_hatching", "tunnel_transit_rail_hatching",
    )

    /** Call from the style-loaded callback of a Liberty style. Never throws. */
    fun apply(style: Style, dark: Boolean) {
        runCatching {
            if (dark) paintDark(style, NIGHT) else paintLight(style)
            CLUTTER.forEach { style.getLayer(it)?.setProperties(PropertyFactory.visibility(Property.NONE)) }
            // Street names in bold, as Google draws them.
            ROAD_NAMES.forEach {
                style.getLayer(it)?.setProperties(PropertyFactory.textFont(arrayOf("Noto Sans Bold")))
            }
        }
    }

    private fun paintLight(style: Style) {
        val land = "#f8f7f7"
        val green = "#d3f8e1"
        style.getLayer("background")?.setProperties(PropertyFactory.backgroundColor(land))
        style.getLayer("water")?.setProperties(PropertyFactory.fillColor("#90daee"))
        listOf("park", "landcover_grass", "landcover_wood").forEach {
            style.getLayer(it)?.setProperties(PropertyFactory.fillColor(green), PropertyFactory.fillOpacity(1f))
        }
        style.getLayer("building")?.setProperties(
            PropertyFactory.fillColor("#e8e9ed"), PropertyFactory.fillOutlineColor("#d6d9e6"),
        )
        // Google shows footprints only when zoomed in close.
        style.getLayer("building")?.setMinZoom(16f)
        style.getLayer("building")?.setMaxZoom(24f)
        style.getLayer("building-3d")?.setProperties(
            PropertyFactory.fillExtrusionColor("#e8e9ed"), PropertyFactory.fillExtrusionOpacity(1f),
        )
        style.getLayer("building-3d")?.setMinZoom(17f)
        // Neutralise Liberty's tan landuse blobs into the land.
        style.layers.forEach { layer ->
            if (layer is FillLayer && layer.id !in GREENS &&
                (layer.id.startsWith("landuse") || layer.id.startsWith("landcover"))
            ) layer.setProperties(PropertyFactory.fillColor(land))
        }
        listOf("landuse_pitch", "landuse_track").forEach {
            style.getLayer(it)?.setProperties(PropertyFactory.fillColor("#a9eac2"), PropertyFactory.fillOpacity(1f))
        }
        style.getLayer("landuse_school")?.setProperties(PropertyFactory.fillColor("#f0eded"), PropertyFactory.fillOpacity(1f))
        MOTORWAY.forEach { style.getLayer(it)?.setProperties(PropertyFactory.lineColor("#8aa4c0")) }
        (MAJOR + STREET).forEach { style.getLayer(it)?.setProperties(PropertyFactory.lineColor("#aab9c9")) }
        SERVICE.forEach { style.getLayer(it)?.setProperties(PropertyFactory.lineColor("#9bacbc")) }
        CASINGS.forEach { style.getLayer(it)?.setProperties(PropertyFactory.lineColor(land)) }
        ROAD_NAMES.forEach {
            style.getLayer(it)?.setProperties(PropertyFactory.textHaloColor("#ffffff"), PropertyFactory.textHaloWidth(1.9f))
        }
    }

    private fun paintDark(style: Style, p: Dark) {
        style.getLayer("background")?.setProperties(PropertyFactory.backgroundColor(p.land))
        style.getLayer("water")?.setProperties(PropertyFactory.fillColor(p.water))
        style.getLayer("waterway_river")?.setProperties(PropertyFactory.lineColor(p.water))
        style.getLayer("park")?.setProperties(PropertyFactory.fillColor(p.green), PropertyFactory.fillOpacity(1f))
        style.getLayer("landcover_grass")?.setProperties(PropertyFactory.fillColor(p.green), PropertyFactory.fillOpacity(0.9f))
        style.getLayer("landcover_wood")?.setProperties(PropertyFactory.fillColor(p.green), PropertyFactory.fillOpacity(0.95f))
        STREET.forEach { style.getLayer(it)?.setProperties(PropertyFactory.lineColor(p.minor)) }
        SERVICE.forEach { style.getLayer(it)?.setProperties(PropertyFactory.lineColor(p.service)) }
        MAJOR.forEach { style.getLayer(it)?.setProperties(PropertyFactory.lineColor(p.major)) }
        MOTORWAY.forEach { style.getLayer(it)?.setProperties(PropertyFactory.lineColor(p.motorway)) }
        CASINGS.forEach { style.getLayer(it)?.setProperties(PropertyFactory.lineColor(p.land)) }
        style.getLayer("building")?.setProperties(
            PropertyFactory.fillColor(p.building), PropertyFactory.fillOutlineColor(p.buildingLine),
        )
        style.getLayer("building")?.setMinZoom(16f)
        style.getLayer("building")?.setMaxZoom(24f)
        style.getLayer("building-3d")?.setProperties(
            PropertyFactory.fillExtrusionColor(p.building), PropertyFactory.fillExtrusionOpacity(1f),
        )
        style.getLayer("building-3d")?.setMinZoom(17f)
        style.layers.forEach { layer ->
            when {
                layer is SymbolLayer -> layer.setProperties(
                    PropertyFactory.textColor(p.label),
                    PropertyFactory.textHaloColor(p.halo),
                    PropertyFactory.textHaloWidth(if (layer.id.startsWith("highway-name")) 1.9f else 1.1f),
                )
                layer is FillLayer && layer.id !in GREENS &&
                    (layer.id.startsWith("landuse") || layer.id.startsWith("landcover")) ->
                    layer.setProperties(PropertyFactory.fillColor(p.other), PropertyFactory.fillOpacity(0.5f))
            }
        }
        listOf("landuse_pitch", "landuse_track").forEach {
            style.getLayer(it)?.setProperties(PropertyFactory.fillColor(p.pitch), PropertyFactory.fillOpacity(1f))
        }
        style.getLayer("aeroway_fill")?.setProperties(PropertyFactory.fillColor(p.commercial), PropertyFactory.fillOpacity(1f))
        listOf("aeroway_runway", "aeroway_taxiway").forEach {
            (style.getLayer(it) as? LineLayer)?.setProperties(PropertyFactory.lineColor(p.service))
        }
    }
}
