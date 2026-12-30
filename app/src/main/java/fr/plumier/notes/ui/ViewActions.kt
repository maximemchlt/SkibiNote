package fr.plumier.notes.ui

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R

/** Ce que montre l'écran d'une note : tout, les outils seuls, ou la page seule. */
internal enum class UiMode { FULL, TOOLS, HIDDEN; fun next() = entries[(ordinal + 1) % entries.size] }

/** Commandes d'affichage de la note, communes aux deux barres. */
internal enum class ViewAction(val icon: ImageVector, @StringRes val label: Int) {
    PAGES(Icons.Filled.GridView, R.string.view_pages),
    POPUP(Icons.Filled.PictureInPicture, R.string.view_popup),
    UI(Icons.Filled.Apps, R.string.view_ui_mode),
    SEARCH(Icons.Filled.Search, R.string.view_search),
    DISPLAY(Icons.Filled.DisplaySettings, R.string.view_display),
    SIDE(Icons.AutoMirrored.Filled.MenuOpen, R.string.view_side),
}

@Composable
internal fun ViewButton(action: ViewAction, onView: (ViewAction) -> Unit) =
    IconButton(onClick = { onView(action) }) { Icon(action.icon, stringResource(action.label)) }

/** Seul bouton qui reste quand la barre est cachée. */
@Composable
internal fun UiModeButton(modifier: Modifier, onView: (ViewAction) -> Unit) =
    Surface(modifier, shape = CircleShape, color = SimpleBarColor.copy(alpha = 0.7f), contentColor = OnSimpleBar, shadowElevation = 2.dp) {
        ViewButton(ViewAction.UI, onView)
    }
