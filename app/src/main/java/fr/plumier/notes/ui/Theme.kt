package fr.plumier.notes.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

val PlumierColors = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCEDE8),
    onPrimaryContainer = Color(0xFF05302C),
    secondary = Color(0xFF4A635F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E7E2),
    onSecondaryContainer = Color(0xFF0B1F1C),
    tertiary = Color(0xFF9A5B13),
    background = Color(0xFFF6F8F7),
    onBackground = Color(0xFF191C1B),
    surface = Color(0xFFF6F8F7),
    onSurface = Color(0xFF191C1B),
    surfaceVariant = Color(0xFFDDE5E2),
    onSurfaceVariant = Color(0xFF414947),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F4F2),
    surfaceContainer = Color(0xFFEAEFED),
    surfaceContainerHigh = Color(0xFFE5EAE8),
    surfaceContainerHighest = Color(0xFFDFE4E2),
    outline = Color(0xFF707976),
    outlineVariant = Color(0xFFC0C9C6),
)

val PlumierDarkColors = darkColorScheme(
    primary = Color(0xFF80D5CB),
    onPrimary = Color(0xFF003732),
    primaryContainer = Color(0xFF005049),
    onPrimaryContainer = Color(0xFF9CF2E7),
    secondary = Color(0xFFB1CCC6),
    onSecondary = Color(0xFF1C3531),
    secondaryContainer = Color(0xFF334B47),
    onSecondaryContainer = Color(0xFFCCE8E2),
    tertiary = Color(0xFFFFB86E),
    background = Color(0xFF1B1D1C),
    onBackground = Color(0xFFE1E3E1),
    surface = Color(0xFF1B1D1C),
    onSurface = Color(0xFFE1E3E1),
    surfaceVariant = Color(0xFF3F4946),
    onSurfaceVariant = Color(0xFFBEC9C5),
    surfaceContainerLowest = Color(0xFF131514),
    surfaceContainerLow = Color(0xFF242726),
    surfaceContainer = Color(0xFF2A2D2C),
    surfaceContainerHigh = Color(0xFF313534),
    surfaceContainerHighest = Color(0xFF3B3F3E),
    outline = Color(0xFF89938F),
    outlineVariant = Color(0xFF3F4946),
)

// Mauve électrique, clair puis sombre
private val VioletColors = PlumierColors.copy(
    primary = Color(0xFF7A1FF0),
    primaryContainer = Color(0xFFEBDCFF),
    onPrimaryContainer = Color(0xFF2A0060),
    secondary = Color(0xFF645378),
    secondaryContainer = Color(0xFFEADDFB),
    onSecondaryContainer = Color(0xFF20102F),
    tertiary = Color(0xFFB0157A),
    background = Color(0xFFF9F6FC),
    onBackground = Color(0xFF1C1A20),
    surface = Color(0xFFF9F6FC),
    onSurface = Color(0xFF1C1A20),
    surfaceVariant = Color(0xFFE6DFEC),
    onSurfaceVariant = Color(0xFF49434F),
    surfaceContainerLow = Color(0xFFF4F0F8),
    surfaceContainer = Color(0xFFEFEAF4),
    surfaceContainerHigh = Color(0xFFEAE4EF),
    surfaceContainerHighest = Color(0xFFE4DEEA),
    outline = Color(0xFF7A7381),
    outlineVariant = Color(0xFFCBC3D2),
    surfaceTint = Color(0xFF7A1FF0),
)

private val VioletDarkColors = PlumierDarkColors.copy(
    primary = Color(0xFFC792FF),
    onPrimary = Color(0xFF3D0085),
    primaryContainer = Color(0xFF5F12C8),
    onPrimaryContainer = Color(0xFFF0E2FF),
    secondary = Color(0xFFD0BFE3),
    onSecondary = Color(0xFF362A47),
    secondaryContainer = Color(0xFF4D3E61),
    onSecondaryContainer = Color(0xFFECDCFF),
    tertiary = Color(0xFFFF8FD0),
    background = Color(0xFF1C1A20),
    onBackground = Color(0xFFE5E1E8),
    surface = Color(0xFF1C1A20),
    onSurface = Color(0xFFE5E1E8),
    surfaceVariant = Color(0xFF484250),
    onSurfaceVariant = Color(0xFFC9C2D0),
    surfaceContainerLowest = Color(0xFF141217),
    surfaceContainerLow = Color(0xFF25222A),
    surfaceContainer = Color(0xFF2B2830),
    surfaceContainerHigh = Color(0xFF332F39),
    surfaceContainerHighest = Color(0xFF3D3943),
    outline = Color(0xFF938C9A),
    outlineVariant = Color(0xFF484250),
    surfaceTint = Color(0xFFC792FF),
)

/** Couleurs de l'appli selon l'accent choisi. */
fun colorsFor(dark: Boolean): ColorScheme = when (ThemeSetting.accent) {
    AccentColor.GREEN -> if (dark) PlumierDarkColors else PlumierColors
    AccentColor.VIOLET -> if (dark) VioletDarkColors else VioletColors
    AccentColor.CUSTOM -> customScheme(dark, ThemeSetting.custom)
}

private val customSchemes = HashMap<Pair<Int, Boolean>, ColorScheme>()

/** Thème à la couleur libre : chaque couleur du thème vert prend la teinte choisie, clarté gardée. Erreurs inchangées. */
private fun customScheme(dark: Boolean, accent: Int): ColorScheme = customSchemes.getOrPut(accent to dark) {
    val b = if (dark) PlumierDarkColors else PlumierColors
    fun t(c: Color) = Color(tintArgb(c.toArgb(), accent))
    fun v(c: Color) = Color(tintArgb(c.toArgb(), accent, vivid = true))
    b.copy(
        primary = v(b.primary), onPrimary = t(b.onPrimary), primaryContainer = v(b.primaryContainer),
        onPrimaryContainer = t(b.onPrimaryContainer), inversePrimary = v(b.inversePrimary),
        secondary = t(b.secondary), onSecondary = t(b.onSecondary), secondaryContainer = t(b.secondaryContainer),
        onSecondaryContainer = t(b.onSecondaryContainer), tertiary = t(b.tertiary), onTertiary = t(b.onTertiary),
        tertiaryContainer = t(b.tertiaryContainer), onTertiaryContainer = t(b.onTertiaryContainer),
        background = t(b.background), onBackground = t(b.onBackground), surface = t(b.surface), onSurface = t(b.onSurface),
        surfaceVariant = t(b.surfaceVariant), onSurfaceVariant = t(b.onSurfaceVariant), surfaceTint = v(b.surfaceTint),
        inverseSurface = t(b.inverseSurface), inverseOnSurface = t(b.inverseOnSurface),
        outline = t(b.outline), outlineVariant = t(b.outlineVariant),
        surfaceBright = t(b.surfaceBright), surfaceDim = t(b.surfaceDim),
        surfaceContainerLowest = t(b.surfaceContainerLowest), surfaceContainerLow = t(b.surfaceContainerLow),
        surfaceContainer = t(b.surfaceContainer), surfaceContainerHigh = t(b.surfaceContainerHigh),
        surfaceContainerHighest = t(b.surfaceContainerHighest),
    )
}

// Éditeur : bandeau d'onglets et barre d'outils, mêmes couleurs en clair et en sombre
val TabStripColor get() = when (ThemeSetting.accent) {
    AccentColor.GREEN -> Color(0xFF0A3B37)
    AccentColor.VIOLET -> Color(0xFF2C0A63)
    AccentColor.CUSTOM -> Color(tintArgb(0xFF0A3B37.toInt(), ThemeSetting.custom, vivid = true))
}
val ToolbarColor get() = when (ThemeSetting.accent) {
    AccentColor.GREEN -> Color(0xFF12645C)
    AccentColor.VIOLET -> Color(0xFF6618D8)
    AccentColor.CUSTOM -> Color(tintArgb(0xFF12645C.toInt(), ThemeSetting.custom, vivid = true))
}
val OnToolbarColor = Color.White

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class AccentColor { GREEN, VIOLET, CUSTOM }

/** Thème choisi, commun à toute l'appli. Lire [mode] ou [accent] dans un composable suffit pour suivre les changements. */
object ThemeSetting {
    private var loaded = false
    private var state by mutableStateOf(ThemeMode.DARK)
    val mode get() = state
    var accent by mutableStateOf(AccentColor.GREEN)
        private set
    /** Couleur libre (ARGB), utilisée quand [accent] vaut CUSTOM. */
    var custom by mutableStateOf(DEFAULT_CUSTOM_ACCENT)
        private set

    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (!loaded) reload(c)
    }

    fun reload(c: Context) {
        loaded = true
        state = ThemeMode.entries.firstOrNull { it.name == prefs(c).getString("theme", null) } ?: ThemeMode.DARK
        accent = AccentColor.entries.firstOrNull { it.name == prefs(c).getString("accent", null) } ?: AccentColor.GREEN
        custom = prefs(c).getInt("accentCustom", DEFAULT_CUSTOM_ACCENT)
    }

    fun setAccent(c: Context, a: AccentColor) {
        accent = a
        prefs(c).edit().putString("accent", a.name).apply()
    }

    fun setCustom(c: Context, color: Int) {
        custom = color
        accent = AccentColor.CUSTOM
        prefs(c).edit().putInt("accentCustom", color).putString("accent", AccentColor.CUSTOM.name).apply()
    }

    fun set(c: Context, m: ThemeMode) {
        state = m
        prefs(c).edit().putString("theme", m.name).apply()
    }
}

/** Icône du lanceur assortie à l'accent : un alias du manifeste par icône, un seul actif. */
object LauncherIcon {
    fun sync(c: Context) {
        val violet = when (ThemeSetting.accent) {
            AccentColor.GREEN -> false
            AccentColor.VIOLET -> true
            AccentColor.CUSTOM -> nearerToViolet(ThemeSetting.custom)
        }
        val pm = c.packageManager
        val green = ComponentName(c.packageName, "fr.plumier.notes.MainActivity")
        val purple = ComponentName(c.packageName, "fr.plumier.notes.VioletLauncher")
        if (violet == (pm.getComponentEnabledSetting(purple) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED)) return
        fun set(name: ComponentName, on: Boolean) = pm.setComponentEnabledSetting(
            name, if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP,
        )
        // la nouvelle d'abord : l'appli garde toujours une icône
        if (violet) { set(purple, true); set(green, false) } else { set(green, true); set(purple, false) }
    }
}
