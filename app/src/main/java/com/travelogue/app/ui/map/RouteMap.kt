package com.travelogue.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.core.designsystem.theme.TravelColors
import com.travelogue.app.domain.RouteStop
import com.travelogue.app.domain.TripRoute
import com.travelogue.app.domain.TripRoutes
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import kotlin.math.roundToInt

/** Space, in dp, the route must keep clear of on each side: buttons and sheets drawn over the map. */
data class MapInsets(val left: Int = 40, val top: Int = 40, val right: Int = 40, val bottom: Int = 40)

/**
 * A real map with the trip's route drawn on it: a line through numbered stops in the order they
 * were visited, along the roads between them where those are known. The map is OpenStreetMap served by OpenFreeMap, which is free and needs no key, in a
 * quiet style tinted with the app theme's colours.
 *
 * When the map can't be loaded (offline and never seen before) the route is still drawn, on a plain
 * background in the theme's colour, so the card is never an empty box.
 *
 * [interactive] off makes it a picture: no panning, and the base map's own names are hidden so only
 * the stops are labelled.
 */
@Composable
fun RouteMap(
    route: TripRoute,
    modifier: Modifier = Modifier,
    interactive: Boolean = false,
    selected: Int? = null,
    insets: MapInsets = MapInsets(),
    onSelect: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    val look = mapLook(Travel.colors)
    val controller = remember { RouteMapController(context, interactive) }
    controller.onSelect = onSelect

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> controller.view.onStart()
                Lifecycle.Event.ON_RESUME -> controller.view.onResume()
                Lifecycle.Event.ON_PAUSE -> controller.view.onPause()
                Lifecycle.Event.ON_STOP -> controller.view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) controller.view.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) controller.view.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            controller.destroy()
        }
    }

    AndroidView(
        factory = { controller.view },
        modifier = modifier,
        update = { controller.show(route, look, selected, insets) },
    )
}

/** The colours the map is drawn in, taken from the theme. */
internal data class MapLook(
    val dark: Boolean,
    val land: Int,
    val water: Int,
    val green: Int,
    val line: Int,
    val onLine: Int,
    val label: Int,
    val halo: Int,
)

internal fun mapLook(c: TravelColors): MapLook {
    val land = if (c.isDark) lerp(c.background, Color.White, 0.04f) else lerp(c.background, Color.White, 0.25f)
    val water = if (c.isDark) lerp(c.background, Color.Black, 0.45f) else lerp(c.background, Color(0xFF8DBBD3), 0.5f)
    val green = if (c.isDark) lerp(land, c.sage, 0.10f) else lerp(land, c.sage, 0.20f)
    return MapLook(
        dark = c.isDark,
        land = land.toArgb(), water = water.toArgb(), green = green.toArgb(),
        line = c.accent.toArgb(), onLine = c.onAccent.toArgb(),
        label = c.ink.toArgb(), halo = land.toArgb(),
    )
}

private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"
private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"
private const val SRC_ROUTE = "tl-route"
private const val SRC_STOPS = "tl-stops"
private const val LAYER_GLOW = "tl-route-glow"
private const val LAYER_LINE = "tl-route-line"
private const val LAYER_STOPS = "tl-stops"

/** Owns one [MapView] and keeps what it shows in step with the route, the theme and the selection. */
private class RouteMapController(context: Context, private val interactive: Boolean) {
    private val appContext = context.applicationContext
    private val density = context.resources.displayMetrics.density
    var onSelect: (Int) -> Unit = {}

    val view: MapView = run {
        MapLibre.getInstance(appContext)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true) // a TextureView can be clipped to the card's rounded corners
            .logoEnabled(false)
            .attributionEnabled(false) // credited in the app's own text over the map
            .compassEnabled(false)
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
            .scrollGesturesEnabled(interactive)
            .zoomGesturesEnabled(interactive)
            .doubleTapGesturesEnabled(interactive)
            .maxZoomPreference(if (interactive) 17.0 else 14.0)
        MapView(context, options).apply { onCreate(null) }
    }

    private var map: MapLibreMap? = null
    private var style: Style? = null
    /** True once the real map failed to load and the plain background took its place: no names can be drawn. */
    private var plain = false
    private var destroyed = false

    private var route: TripRoute = TripRoute.Empty
    private var look: MapLook? = null
    private var selected: Int? = null
    private var insets = MapInsets()

    private var styledFor: MapLook? = null
    private var drawnRoute: TripRoute? = null
    private var drawnSelected: Int? = -1
    /** The corners last fitted in view: south, west, north, east. */
    private var framedBox: List<Double>? = null
    private var framedInsets: MapInsets? = null
    private var framedSelected: Int? = null

    init {
        view.addOnDidFailLoadingMapListener {
            // No connection and nothing cached: fall back to a plain background once.
            if (!plain && !destroyed) {
                plain = true
                styledFor = null
                sync()
            }
        }
        view.getMapAsync { m ->
            if (destroyed) return@getMapAsync
            map = m
            m.uiSettings.setAttributionGravity(Gravity.BOTTOM or Gravity.END)
            m.addOnMapClickListener { point ->
                if (!interactive) return@addOnMapClickListener false
                val hit = m.queryRenderedFeatures(m.projection.toScreenLocation(point), LAYER_STOPS).firstOrNull()
                val number = hit?.getNumberProperty("n")?.toInt() ?: return@addOnMapClickListener false
                onSelect(number)
                true
            }
            sync()
        }
    }

    fun show(route: TripRoute, look: MapLook, selected: Int?, insets: MapInsets) {
        this.route = route
        this.look = look
        this.selected = selected
        this.insets = insets
        sync()
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        runCatching { view.onPause(); view.onStop(); view.onDestroy() }
    }

    private fun sync() {
        val m = map ?: return
        val look = look ?: return
        if (destroyed) return
        if (styledFor != look) {
            styledFor = look
            style = null
            drawnRoute = null
            framedBox = null
            val builder = if (plain) Style.Builder().fromJson(plainStyle(look)) else Style.Builder().fromUri(if (look.dark) STYLE_DARK else STYLE_LIGHT)
            m.setStyle(builder) { loaded ->
                if (destroyed) return@setStyle
                style = loaded
                if (!plain) tint(loaded, look)
                addRouteLayers(loaded, look)
                sync()
            }
            return
        }
        val s = style ?: return
        if (drawnRoute != route || drawnSelected != selected) {
            addStopImages(s, look)
            (s.getSource(SRC_ROUTE) as? GeoJsonSource)?.setGeoJson(routeJson(route))
            (s.getSource(SRC_STOPS) as? GeoJsonSource)?.setGeoJson(stopsJson(route, selected))
            drawnRoute = route
            drawnSelected = selected
        }
        frame(m)
    }

    /** Fits the whole route in view; when a stop is picked on the full map, glides to it instead. */
    private fun frame(m: MapLibreMap) {
        if (route.isEmpty) return
        if (view.width == 0 || view.height == 0) {
            view.post { if (!destroyed) sync() }
            return
        }
        val pad = intArrayOf(insets.left, insets.top, insets.right, insets.bottom).map { (it * density).roundToInt() }
        // The whole line, not just the stops: a road can swing well outside them.
        val line = TripRoutes.line(route.stops)
        val box = listOf(line.minOf { it.latitude }, line.minOf { it.longitude }, line.maxOf { it.latitude }, line.maxOf { it.longitude })
        if (framedBox != box || framedInsets != insets) {
            val first = framedBox == null
            framedBox = box
            framedInsets = insets
            framedSelected = selected
            val update = if (route.stops.size == 1) {
                m.setPadding(pad[0], pad[1], pad[2], pad[3])
                CameraUpdateFactory.newLatLngZoom(LatLng(box[0], box[1]), 11.5)
            } else {
                m.setPadding(0, 0, 0, 0)
                val corners = listOf(LatLng(box[0], box[1]), LatLng(box[2], box[3]))
                CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(corners).build(), pad[0], pad[1], pad[2], pad[3])
            }
            runCatching { if (first) m.moveCamera(update) else m.easeCamera(update, 500) }
            return
        }
        if (interactive && framedSelected != selected) {
            framedSelected = selected
            val stop = route.stops.firstOrNull { it.number == selected } ?: return
            m.setPadding(pad[0], pad[1], pad[2], pad[3])
            runCatching { m.easeCamera(CameraUpdateFactory.newLatLng(LatLng(stop.point.latitude, stop.point.longitude)), 500) }
        }
    }

    /** Recolours the base map with the theme and quietens it: no road numbers, and no names at all on the card. */
    private fun tint(s: Style, look: MapLook) {
        s.layers.forEach { layer ->
            runCatching {
                when {
                    layer is BackgroundLayer -> layer.setProperties(PropertyFactory.backgroundColor(look.land))
                    layer is FillLayer && layer.id == "water" -> layer.setProperties(PropertyFactory.fillColor(look.water))
                    layer is FillLayer && (layer.id == "park" || layer.id.contains("wood")) -> layer.setProperties(PropertyFactory.fillColor(look.green))
                    layer is SymbolLayer && (!interactive || Regex("highway|road|shield").containsMatchIn(layer.id)) ->
                        layer.setProperties(PropertyFactory.visibility(Property.NONE))
                }
            }
        }
    }

    private fun addRouteLayers(s: Style, look: MapLook) {
        s.addSource(GeoJsonSource(SRC_ROUTE, routeJson(TripRoute.Empty)))
        s.addSource(GeoJsonSource(SRC_STOPS, stopsJson(TripRoute.Empty, null)))
        s.addLayer(
            LineLayer(LAYER_GLOW, SRC_ROUTE).withProperties(
                PropertyFactory.lineColor(look.line), PropertyFactory.lineWidth(7f), PropertyFactory.lineOpacity(0.12f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        s.addLayer(
            LineLayer(LAYER_LINE, SRC_ROUTE).withProperties(
                PropertyFactory.lineColor(look.line), PropertyFactory.lineWidth(2.6f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        val stops = SymbolLayer(LAYER_STOPS, SRC_STOPS).withProperties(
            PropertyFactory.iconImage(Expression.get("icon")),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(false),
        )
        // Names need the map's own lettering, which the plain fallback doesn't have.
        if (!plain) {
            stops.setProperties(
                PropertyFactory.textField(Expression.get("name")),
                PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                PropertyFactory.textSize(12f),
                PropertyFactory.textMaxWidth(8.5f),
                PropertyFactory.textAnchor(Expression.get("anchor")),
                PropertyFactory.textOffset(Expression.get("offset")),
                PropertyFactory.textJustify(Expression.get("justify")),
                // Two names that would collide: the later one is dropped, its dot stays.
                PropertyFactory.textAllowOverlap(false),
                PropertyFactory.textOptional(true),
                PropertyFactory.textColor(look.label),
                PropertyFactory.textHaloColor(look.halo),
                PropertyFactory.textHaloWidth(1.6f),
            )
        }
        s.addLayer(stops)
    }

    private fun addStopImages(s: Style, look: MapLook) {
        route.stops.forEach { stop ->
            val isSelected = stop.number == selected
            val name = iconName(stop.number, isSelected)
            if (s.getImage(name) == null) s.addImage(name, stopBitmap(stop.number, isSelected, look))
        }
    }

    private fun iconName(number: Int, selected: Boolean) = "tl-stop-$number${if (selected) "-on" else ""}"

    /** A numbered dot: the theme's accent with a white ring, larger with a soft halo when picked. */
    private fun stopBitmap(number: Int, selected: Boolean, look: MapLook): Bitmap {
        val radius = (if (selected) 17f else 13f) * density
        val ring = 2.5f * density
        val halo = if (selected) 6f * density else 0f
        val shadow = 2f * density
        val size = ((radius + halo + shadow) * 2).roundToInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (selected) {
            paint.color = look.line
            paint.alpha = 56
            canvas.drawCircle(c, c, radius + halo, paint)
        }
        paint.color = 0x33000000
        canvas.drawCircle(c, c + shadow * 0.6f, radius, paint)
        paint.color = android.graphics.Color.WHITE
        canvas.drawCircle(c, c, radius, paint)
        paint.color = look.line
        canvas.drawCircle(c, c, radius - ring, paint)
        paint.color = look.onLine
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = (if (selected) 15f else 12.5f) * density * (if (number > 9) 0.86f else 1f)
        canvas.drawText(number.toString(), c, c - (paint.descent() + paint.ascent()) / 2, paint)
        return bitmap
    }

    private fun routeJson(route: TripRoute): String {
        val coordinates = JSONArray()
        TripRoutes.line(route.stops).forEach { coordinates.put(JSONArray().put(it.longitude).put(it.latitude)) }
        // A line needs two points; a lone stop has no route to draw.
        if (coordinates.length() < 2) return """{"type":"FeatureCollection","features":[]}"""
        return JSONObject()
            .put("type", "Feature")
            .put("properties", JSONObject())
            .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coordinates))
            .toString()
    }

    private fun stopsJson(route: TripRoute, selected: Int?): String {
        val features = JSONArray()
        val west = route.stops.minOfOrNull { it.point.longitude } ?: 0.0
        val east = route.stops.maxOfOrNull { it.point.longitude } ?: 0.0
        route.stops.forEach { stop ->
            // A stop towards the right edge is named on its left, so the name stays on the map.
            val nameOnLeft = east > west && (stop.point.longitude - west) / (east - west) > 0.6
            val reach = if (stop.number == selected) 2.0 else 1.6
            features.put(
                JSONObject()
                    .put("type", "Feature")
                    .put(
                        "properties",
                        JSONObject()
                            .put("n", stop.number)
                            .put("icon", iconName(stop.number, stop.number == selected))
                            .put("name", stopLabel(stop))
                            .put("anchor", if (nameOnLeft) "right" else "left")
                            .put("justify", if (nameOnLeft) "right" else "left")
                            .put("offset", JSONArray().put(if (nameOnLeft) -reach else reach).put(0.0)),
                    )
                    .put("geometry", JSONObject().put("type", "Point").put("coordinates", JSONArray().put(stop.point.longitude).put(stop.point.latitude))),
            )
        }
        return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
    }

    private fun plainStyle(look: MapLook): String =
        """{"version":8,"sources":{},"layers":[{"id":"background","type":"background","paint":{"background-color":"${hex(look.land)}"}}]}"""

    private fun hex(argb: Int) = String.format("#%06X", argb and 0xFFFFFF)
}

/** What a stop is called on the map: its first place, and how many more share the dot. */
internal fun stopLabel(stop: RouteStop): String = if (stop.extraPlaces > 0) "${stop.name} +${stop.extraPlaces}" else stop.name
