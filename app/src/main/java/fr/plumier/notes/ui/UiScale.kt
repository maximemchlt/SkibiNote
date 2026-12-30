package fr.plumier.notes.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration

/** Taille de l'interface en pourcentage, appliquée par HomeActivity.attachBaseContext. */
object UiScale {
    private var loaded = false
    private var state by mutableIntStateOf(100)
    val percent get() = state

    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        state = cleanScale(prefs(c).getInt("ui_scale", 100))
    }

    /** Relit la préférence ; vrai si l'échelle a changé (l'activité est alors à recréer). */
    fun reload(c: Context): Boolean {
        val before = state
        loaded = false
        load(c)
        return state != before
    }

    /** Enregistre puis recrée l'activité pour appliquer la nouvelle densité. */
    fun set(activity: Activity, percent: Int) {
        state = cleanScale(percent)
        prefs(activity).edit().putInt("ui_scale", state).apply()
        activity.recreate()
    }
}

/** Bornée à 80..140 et arrondie au pas de 5. */
fun cleanScale(value: Int): Int = ((value.coerceIn(80, 140) + 2) / 5 * 5).coerceIn(80, 140)

/** Largeur utile en dp : Android ne corrige pas screenWidthDp quand on change la densité. */
@Composable
fun uiWidthDp(): Int = LocalConfiguration.current.screenWidthDp * 100 / UiScale.percent

/** Activité qui héberge ce contexte : le contexte Compose n'est pas toujours l'activité elle-même. */
internal fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
