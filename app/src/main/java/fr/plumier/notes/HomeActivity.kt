package fr.plumier.notes

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.PowerManager
import android.view.KeyEvent
import fr.plumier.notes.editor.PenButton
import fr.plumier.notes.editor.PenButtons
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import fr.plumier.notes.export.DriveBackup
import fr.plumier.notes.ui.EditorScreen
import fr.plumier.notes.ui.LauncherIcon
import fr.plumier.notes.ui.LibraryScreen
import fr.plumier.notes.ui.NoteTab
import fr.plumier.notes.ui.NoteTabsSaver
import fr.plumier.notes.ui.SkibiShapes
import fr.plumier.notes.ui.SkibiType
import fr.plumier.notes.ui.ThemeMode
import fr.plumier.notes.ui.ThemeSetting
import fr.plumier.notes.ui.UiScale
import fr.plumier.notes.ui.colorsFor
import kotlin.math.roundToInt

/** Activité unique, ouverte par deux alias du manifeste, un par icône. L'un s'appelle « MainActivity » : les raccourcis d'avant la 1.1 marchent encore. */
class HomeActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        UiScale.load(newBase)
        // avant tout accès à resources : la densité ne se change plus après
        if (UiScale.percent != 100) {
            applyOverrideConfiguration(Configuration().apply {
                densityDpi = (newBase.resources.configuration.densityDpi * UiScale.percent / 100f).roundToInt()
            })
        }
    }

    /** Fond de la fenêtre et icônes système : suivent le thème de l'appli, pas seulement celui de la tablette. */
    private fun applyTheme(dark: Boolean, editor: Boolean = false) {
        val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        // éditeur : la barre d'état est sur le bandeau d'onglets foncé, icônes claires
        enableEdgeToEdge(if (editor) SystemBarStyle.dark(Color.TRANSPARENT) else bars, bars)
        window.setBackgroundDrawable(ColorDrawable(colorsFor(dark).background.toArgb()))
    }

    override fun onStop() {
        super.onStop()
        DriveBackup.get(this).scheduleIfChanged()
        // Android ferme l'appli quand son ancienne icône disparaît : seulement si on l'a vraiment quittée,
        // pas derrière un sélecteur de fichier ou l'appareil photo (le résultat serait perdu), ni écran éteint
        if (!awayForResult && !isChangingConfigurations && getSystemService(PowerManager::class.java).isInteractive) LauncherIcon.sync(this)
    }

    private var awayForResult = false // une autre appli a été ouverte depuis celle-ci

    override fun onStart() { super.onStart(); awayForResult = false }

    @Deprecated("Point de passage de tous les lancements, y compris ceux des contrats de résultat")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        awayForResult = true
        @Suppress("DEPRECATION") super.startActivityForResult(intent, requestCode, options)
    }

    @Deprecated("Idem pour l'impression")
    override fun startIntentSenderForResult(
        intent: IntentSender, requestCode: Int, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int, extraFlags: Int, options: Bundle?,
    ) {
        awayForResult = true
        @Suppress("DEPRECATION") super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    private var penDown = -1L // instant du dernier appui traité

    /** Les stylets Xiaomi envoient des touches ; elles ne sont prises que si un éditeur est ouvert. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val button = when (event.keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY -> PenButton.LOWER
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> PenButton.UPPER
            else -> null
        }
        if (button == null || PenButtons.handler == null) return super.dispatchKeyEvent(event)
        // après un toucher, Android garde pour lui le premier appui sur Page haut / bas (sortie du mode tactile) : seul son relâchement arrive ici
        if (event.downTime != penDown) { penDown = event.downTime; PenButtons.press(button, event.downTime) }
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeSetting.load(this)
        // dès la première image : sinon éclair blanc au lancement en mode sombre, icônes système mal teintées
        val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        applyTheme(
            when (ThemeSetting.mode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            },
        )
        super.onCreate(savedInstanceState)
        setContent {
            val dark = when (ThemeSetting.mode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            MaterialTheme(colorScheme = colorsFor(dark), shapes = SkibiShapes, typography = SkibiType) {
                Surface(Modifier.fillMaxSize()) {
                    var noteId by rememberSaveable { mutableStateOf<Long?>(null) }
                    var startPage by rememberSaveable { mutableIntStateOf(0) }
                    var assistant by rememberSaveable { mutableStateOf(false) }
                    // garde le défilement et la recherche de la bibliothèque pendant qu'un carnet est ouvert
                    val saveable = rememberSaveableStateHolder()
                    var openSeq by rememberSaveable { mutableIntStateOf(0) }
                    // carnets ouverts en onglets, 8 au plus : le plus ancien sort
                    var tabs by rememberSaveable(stateSaver = NoteTabsSaver) { mutableStateOf(emptyList<NoteTab>()) }
                    val open = { id: Long, page: Int ->
                        val old = tabs.firstOrNull { it.id == id }
                        // une page précise (recherche, assistant) gagne ; -1 = simple ouverture, on revient où l'on était
                        startPage = if (page >= 0) page else old?.page ?: 0
                        if (old == null) tabs = (tabs + NoteTab(id, "", startPage)).takeLast(8)
                        openSeq++
                        noteId = id
                    }
                    val closeTab = { id: Long ->
                        val i = tabs.indexOfFirst { it.id == id }
                        tabs = tabs.filter { it.id != id }
                        if (id == noteId) {
                            val next = tabs.getOrNull(i.coerceIn(0, (tabs.size - 1).coerceAtLeast(0)))
                            if (next == null) { noteId = null } else { open(next.id, -1) }
                        }
                    }
                    LaunchedEffect(dark, noteId != null, ThemeSetting.accent, ThemeSetting.custom) { applyTheme(dark, noteId != null) }
                    // transitions courtes et sans rebond ; la sortie finit avant que l'entrée soit complète
                    AnimatedContent(
                        targetState = noteId,
                        transitionSpec = {
                            (fadeIn(tween(200, delayMillis = 40)) + scaleIn(tween(200, delayMillis = 40), initialScale = 0.98f))
                                .togetherWith(fadeOut(tween(120)))
                        },
                        label = "screen",
                    ) { id ->
                        // l'écran sortant reste composé pendant la transition : il ne doit plus réagir au retour
                        val active = transition.targetState == EnterExitState.Visible
                        when (id) {
                            null -> saveable.SaveableStateProvider("library") {
                                LibraryScreen(onOpen = open, assistant = assistant, onAssistant = { assistant = it }, active = active)
                            }
                            // chaque carnet a son écran (et son ViewModel) : un renvoi de l'assistant vers un autre carnet repart d'un écran neuf
                            else -> EditorScreen(
                                id, startPage = startPage, onBack = { noteId = null },
                                assistant = assistant, onAssistant = { assistant = it }, onOpenNote = open, active = active,
                                tabs = tabs, openSeq = openSeq,
                                onTab = { tab -> tabs = tabs.map { if (it.id == tab.id) tab else it } },
                                onCloseTab = closeTab, onDropTab = { gone -> tabs = tabs.filter { it.id != gone } },
                            )
                        }
                    }
                }
            }
        }
    }
}
