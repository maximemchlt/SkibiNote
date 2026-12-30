package fr.plumier.notes.editor

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.plumier.notes.ui.ThemeSetting
import fr.plumier.notes.ui.UiScale
import fr.plumier.notes.ui.findActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Clés de « settings » qu'une configuration emporte : apparence, réglages, stylos, outils, barre flottante. */
internal val profileKeys = setOf(
    "theme", "accent", "accentCustom", "ui_scale",
    "fingerDraws", "twoFingerUndo", "lowerButton", "upperButton", "floatingBar", "calc", "singleBar", "horizontal", "twoPages", "tint",
    "showAnnotations", "recognizeShapes", "alignObjects", "showClosed", "zoomLocked", "scrollBar", "pagePill", "barBottom",
    "barThemed", "toolOrder", "hiddenButtons",
    "pens", "penActive",
    "pen", "penColor", "penWidth", "hlColor", "hlWidth", "eraserRadius", "partialErase", "eraseKinds", "eraserAutoReturn",
    "lassoKinds", "straight", "shapeFill", "shapeAlpha", "shapeKind", "customColors", "line", "dashLen", "dashGap", "pressureSens", "smoothing",
    "textSize", "textColor", "textFont", "textAlign",
    "floatX", "floatY", "floatVertical",
)

/** Une configuration nommée : valeurs typées (Boolean, Int, Float, String) des clés présentes. */
data class Profile(val name: String, val values: Map<String, Any>)

internal fun snapshotOf(all: Map<String, *>): Map<String, Any> = buildMap {
    all.forEach { (k, v) -> if (k in profileKeys && (v is Boolean || v is Int || v is Float || v is String)) put(k, v) }
}

// changent dès qu'on prend un autre stylo : ne font pas une autre configuration
private val inHand = setOf("penActive", "pen", "penColor", "penWidth", "hlColor", "hlWidth", "line", "shapeKind")

/** Réglages de l'éditeur tels qu'enregistrés dans « settings ». */
internal fun Settings.toPrefs(): Map<String, Any> = mapOf(
    "fingerDraws" to fingerDraws, "twoFingerUndo" to twoFingerUndo, "lowerButton" to lowerButton.name, "upperButton" to upperButton.name,
    "floatingBar" to floatingBar, "calc" to calc, "singleBar" to simpleBar, "horizontal" to horizontal, "twoPages" to twoPages, "tint" to tint.name,
    "showAnnotations" to showAnnotations, "recognizeShapes" to recognizeShapes, "alignObjects" to alignObjects, "showClosed" to showClosed,
    "zoomLocked" to zoomLocked, "scrollBar" to scrollBar.name, "pagePill" to pagePill, "barBottom" to barBottom, "barThemed" to barThemed,
    "toolOrder" to toolOrder.joinToString(",") { it.name }, "hiddenButtons" to hiddenButtons.joinToString(",") { it.name },
)

internal fun SharedPreferences.Editor.putAll(values: Map<String, Any>) = apply {
    values.forEach { (k, v) ->
        when (v) {
            is Boolean -> putBoolean(k, v)
            is Int -> putInt(k, v)
            is Float -> putFloat(k, v)
            is String -> putString(k, v)
        }
    }
}

private val defaults = Settings().toPrefs()

/** Les réglages [current] sont-ils encore ceux de cette configuration ? Une clé jamais écrite vaut son défaut. */
internal fun Profile.matches(current: Map<String, Any>) =
    (values.keys + defaults.keys - inHand).all { k -> (values[k] ?: defaults[k]) == (current[k] ?: defaults[k]) }

internal fun encodeProfiles(list: List<Profile>): String = buildJsonArray {
    list.forEach { p ->
        add(buildJsonObject {
            put("name", p.name)
            put("values", buildJsonObject {
                p.values.forEach { (k, v) ->
                    val type = when (v) { is Boolean -> "b"; is Int -> "i"; is Float -> "f"; else -> "s" }
                    put(k, JsonArray(listOf(JsonPrimitive(type), JsonPrimitive(v.toString()))))
                }
            })
        })
    }
}.toString()

private fun decodeValue(type: String, v: String): Any? = when (type) {
    "b" -> v.toBooleanStrictOrNull()
    "i" -> v.toIntOrNull()
    "f" -> v.toFloatOrNull()
    "s" -> v
    else -> null
}

/** Lecture tolérante : tout ce qui est illisible ou hors liste blanche est ignoré. */
internal fun decodeProfiles(s: String?): List<Profile> {
    val array = runCatching { Json.parseToJsonElement(s!!) as JsonArray }.getOrNull() ?: return emptyList()
    return array.mapNotNull { item ->
        val o = item as? JsonObject ?: return@mapNotNull null
        val name = (o["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
        val values = o["values"] as? JsonObject ?: return@mapNotNull null
        Profile(name, buildMap {
            values.forEach { (k, e) ->
                val pair = (e as? JsonArray)?.map { (it as? JsonPrimitive)?.content } ?: return@forEach
                if (k !in profileKeys || pair.size != 2) return@forEach
                decodeValue(pair[0] ?: return@forEach, pair[1] ?: return@forEach)?.let { put(k, it) }
            }
        })
    }
}

/** Configurations enregistrées, dans l'ordre de création. */
object Profiles {
    private var loaded = false
    var list by mutableStateOf(emptyList<Profile>())
        private set
    /** Nom de la dernière configuration appliquée ou enregistrée. */
    var last by mutableStateOf<String?>(null)
        private set
    /** Réglages remplacés par la dernière application : on peut y revenir, tant que l'appli reste ouverte. */
    var before by mutableStateOf<Map<String, Any>?>(null)
        private set
    private val _version = MutableStateFlow(0)
    /** Augmente à chaque application : ceux qui gardent des réglages en mémoire les relisent. */
    val version: StateFlow<Int> = _version

    private fun prefs(c: Context) = c.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private fun settings(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        list = decodeProfiles(prefs(c).getString("list", null))
        last = prefs(c).getString("last", null)
    }

    fun current(c: Context): Map<String, Any> = snapshotOf(settings(c).all)

    fun find(name: String) = list.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun store(c: Context, newList: List<Profile>, newLast: String?) {
        list = newList
        last = newLast
        prefs(c).edit().putString("list", encodeProfiles(newList)).putString("last", newLast).apply()
    }

    /** Enregistre les réglages actuels sous [name] ; une configuration du même nom est remplacée à sa place. */
    fun save(c: Context, name: String) {
        val old = find(name)
        val p = Profile(name, current(c))
        store(c, if (old == null) list + p else list.map { if (it == old) p else it }, name)
    }

    fun rename(c: Context, old: String, name: String) =
        store(c, list.map { if (it.name == old) it.copy(name = name) else it }, if (last == old) name else last)

    fun delete(c: Context, name: String) = store(c, list.filterNot { it.name == name }, last.takeIf { it != name })

    fun apply(c: Context, p: Profile) {
        write(c, p.values)
        store(c, list, p.name)
    }

    fun undo(c: Context) {
        write(c, before ?: return)
        before = null
        store(c, list, null)
    }

    fun reset(c: Context) {
        write(c, emptyMap())
        store(c, list, null)
    }

    /** Une clé absente de [values] est retirée : elle reprend son défaut. */
    private fun write(c: Context, values: Map<String, Any>) {
        before = current(c)
        val e = settings(c).edit()
        (profileKeys - values.keys).forEach { e.remove(it) }
        e.putAll(values).apply()
        ThemeSetting.reload(c)
        val rescaled = UiScale.reload(c)
        _version.value++
        if (rescaled) c.findActivity()?.recreate()
    }
}
