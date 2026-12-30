package fr.plumier.notes.data

import android.content.Context
import fr.plumier.notes.model.PageStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class PageTemplate(val name: String, val style: PageStyle)

/** Modèles de page créés par l'utilisateur, communs à tous les carnets. */
class Templates(context: Context) {
    private val prefs = context.getSharedPreferences("templates", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val _all = MutableStateFlow(
        runCatching { json.decodeFromString<List<PageTemplate>>(prefs.getString("all", "[]")!!) }.getOrDefault(emptyList())
    )
    val all: StateFlow<List<PageTemplate>> = _all

    /** Un modèle du même nom est remplacé. */
    fun save(t: PageTemplate) = store(_all.value.filter { it.name != t.name } + t)
    fun delete(name: String) = store(_all.value.filter { it.name != name })

    private fun store(l: List<PageTemplate>) {
        _all.value = l
        prefs.edit().putString("all", json.encodeToString(l)).apply()
    }
}
