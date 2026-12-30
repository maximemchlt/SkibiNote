package fr.plumier.notes.ai

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.plumier.notes.R
import fr.plumier.notes.canvas.PageRenderer
import fr.plumier.notes.geometry.TextHeight
import fr.plumier.notes.model.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AiScope { PAGE, NOTE, ALL }

enum class AiTab(@StringRes val label: Int) {
    CHAT(R.string.ai_tab_chat), STUDY(R.string.ai_tab_study), WRITE(R.string.ai_tab_write),
    MATHS(R.string.ai_tab_maths), DIAGRAM(R.string.ai_tab_diagram),
}

enum class AiAct(val tab: AiTab, @StringRes val label: Int) {
    SUMMARY(AiTab.STUDY, R.string.ai_act_summary), NOTIONS(AiTab.STUDY, R.string.ai_act_notions),
    EXERCISES(AiTab.STUDY, R.string.ai_act_exercises), CARDS(AiTab.STUDY, R.string.ai_act_cards),
    QUIZ(AiTab.STUDY, R.string.ai_act_quiz), TRUE_FALSE(AiTab.STUDY, R.string.ai_act_tf),
    OPEN(AiTab.STUDY, R.string.ai_act_open),
    FIX(AiTab.WRITE, R.string.ai_act_fix), REWRITE(AiTab.WRITE, R.string.ai_act_rewrite),
    SIMPLIFY(AiTab.WRITE, R.string.ai_act_simplify), TRANSLATE(AiTab.WRITE, R.string.ai_act_translate),
    EXPAND(AiTab.WRITE, R.string.ai_act_expand), STRUCTURE(AiTab.WRITE, R.string.ai_act_structure),
    RECOGNIZE(AiTab.MATHS, R.string.ai_act_recognize), SOLVE(AiTab.MATHS, R.string.ai_act_solve),
    EXPLAIN(AiTab.MATHS, R.string.ai_act_explain), ERRORS(AiTab.MATHS, R.string.ai_act_errors),
    PLOT(AiTab.MATHS, R.string.ai_act_plot),
    DIAGRAM(AiTab.DIAGRAM, R.string.ai_act_diagram),
}

/** Page citée par le modèle : [label] est son nom affiché (« p. 3 »), [index] part de 0. */
class AiRef(val label: String, val noteId: Long, val index: Int)

/** Contexte de l'éditeur au moment de la demande ; [selected] : bloc de texte tapé sélectionné (id, texte). */
data class AiCtx(val noteId: Long?, val page: Int, val scope: AiScope, val selected: Pair<Long, String>?)

class AiMsg(val user: Boolean, val text: String, val refs: Map<Int, AiRef>)

sealed interface AiFailure {
    class Ai(val kind: AiError, val detail: String? = null) : AiFailure
    data object Empty : AiFailure
    data object Unusable : AiFailure
    data object NoPages : AiFailure
    data object KeyFormat : AiFailure
}

/** [tab] : onglet où la demande a eu lieu. */
class AiProblem(val tab: AiTab, val why: AiFailure)

sealed class AiOut(val title: String, val refs: Map<Int, AiRef>)

/** [before] : (id du bloc, texte d'origine) quand l'écriture porte sur un bloc sélectionné. */
class OutText(title: String, val text: String, refs: Map<Int, AiRef>, val before: Pair<Long, String>? = null) : AiOut(title, refs) {
    var applied by mutableStateOf(false)
}
class OutCards(title: String, val cards: Cards, refs: Map<Int, AiRef>) : AiOut(title, refs)
class OutQuiz(title: String, val quiz: Quiz, refs: Map<Int, AiRef>) : AiOut(title, refs)
class OutOpen(title: String, val open: OpenQuestions, refs: Map<Int, AiRef>) : AiOut(title, refs)
class OutPlot(title: String, val plot: Plot) : AiOut(title, emptyMap())
class OutDiagram(title: String, val diagram: Diagram) : AiOut(title, emptyMap())

/**
 * État de l'assistant : survit au changement de page ou de carnet, la demande en cours continue.
 * Une seule demande à la fois. Aucune clé ni contenu de page n'est écrit dans un journal.
 */
class AssistantViewModel(private val app: Application) : AndroidViewModel(app) {
    private val client = AiClient(app)
    private val source = PageSource(app)
    private val prefs = app.getSharedPreferences("ai", Context.MODE_PRIVATE) // fichier exclu de la sauvegarde
    private val height: TextHeight = { PageRenderer.textHeight(it) }
    private var job: Job? = null

    var hasKey by mutableStateOf(AiKey.has(app)); private set
    var consent by mutableStateOf(prefs.getBoolean(CONSENT, false)); private set
    var checking by mutableStateOf(false); private set
    var keyProblem by mutableStateOf<AiFailure?>(null); private set

    var tab by mutableStateOf(AiTab.CHAT)
    var scope by mutableStateOf(AiScope.PAGE)
    var language by mutableIntStateOf(0)
    var question by mutableStateOf("")
    var focus by mutableStateOf("")

    val messages = mutableStateListOf<AiMsg>()
    /** Question en cours d'envoi, affichée avant sa réponse. */
    var pending by mutableStateOf<String?>(null); private set
    var running by mutableStateOf<AiTab?>(null); private set
    /** Texte reçu pour l'instant, et ses renvois. */
    var live by mutableStateOf(""); private set
    var liveRefs by mutableStateOf<Map<Int, AiRef>>(emptyMap()); private set
    var problem by mutableStateOf<AiProblem?>(null); private set
    val outputs = mutableStateMapOf<AiTab, AiOut>()
    /** Choix du QCM (question → indice) et fiches retournées / réponses dévoilées, pour le résultat d'Étudier affiché. */
    val picked = mutableStateMapOf<Int, Int>()
    val revealed = mutableStateMapOf<Int, Boolean>()

    // --- clé et accord

    fun accept() {
        prefs.edit().putBoolean(CONSENT, true).apply()
        consent = true
    }

    fun revoke() {
        stop()
        prefs.edit().putBoolean(CONSENT, false).apply()
        consent = false
    }

    /** Vérifie la clé par une petite demande, et ne l'enregistre que si Google l'accepte. Vaut accord (la case est cochée). */
    fun saveKey(key: String) {
        if (checking) return
        keyProblem = null
        if (!AiKey.valid(key.trim())) { keyProblem = AiFailure.KeyFormat; return }
        checking = true
        viewModelScope.launch {
            try {
                client.check(key.trim())
                withContext(Dispatchers.IO) { AiKey.save(app, key) }
                hasKey = true
                accept()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                keyProblem = (e as? AiException).let { AiFailure.Ai(it?.kind ?: AiError.SERVER, it?.detail) }
            } finally {
                checking = false
            }
        }
    }

    fun deleteKey() {
        stop()
        hasKey = false
        viewModelScope.launch(Dispatchers.IO) { AiKey.clear(app) }
    }

    // --- demandes

    fun stop() { job?.cancel() }

    fun newChat() {
        if (running == AiTab.CHAT) stop()
        messages.clear()
        problem = null
    }

    /** Pages qui seraient envoyées, pour afficher leur nombre avant l'envoi. */
    suspend fun select(c: AiCtx, query: String): Selection {
        val id = c.noteId
        return when {
            id == null || c.scope == AiScope.ALL -> source.all(query)
            c.scope == AiScope.PAGE -> source.page(id, c.page)
            else -> source.notebook(id, c.page)
        }
    }

    private fun refsOf(sel: Selection, scope: AiScope): Map<Int, AiRef> = sel.items.associate {
        val n = it.index + 1
        it.ref to AiRef(
            if (scope == AiScope.ALL) app.getString(R.string.ai_page_in, n, it.title) else app.getString(R.string.ai_page_label, n),
            it.noteId, it.index,
        )
    }

    /**
     * Lance une demande ; false si une autre est en cours ou s'il n'y a pas de clé. [body] renvoie le texte reçu (alors [commit] le range,
     * y compris s'il est coupé ou arrêté) ou null s'il a tout rangé lui-même.
     */
    private fun launch(
        tab: AiTab, c: AiCtx, query: String, withPages: Boolean,
        commit: ((String, Map<Int, AiRef>) -> Unit)?,
        body: suspend (List<AiPage>, Map<Int, AiRef>) -> String?,
    ): Boolean {
        if (running != null || !hasKey) return false
        running = tab; problem = null; live = ""; liveRefs = emptyMap()
        var refs: Map<Int, AiRef> = emptyMap()
        job = viewModelScope.launch {
            try {
                var pages = emptyList<AiPage>()
                if (withPages) {
                    val sel = select(c, query)
                    if (sel.pages == 0) { problem = AiProblem(tab, AiFailure.NoPages); return@launch }
                    refs = refsOf(sel, c.scope); liveRefs = refs
                    pages = source.build(sel)
                }
                val text = body(pages, refs)
                if (text != null && commit != null) {
                    if (text.isBlank()) problem = AiProblem(tab, AiFailure.Empty) else commit(text, refs)
                }
            } catch (e: AiException) {
                if (e.kind == AiError.NO_KEY) hasKey = AiKey.has(app)
                problem = AiProblem(tab, AiFailure.Ai(e.kind, e.detail))
                if (live.isNotBlank()) commit?.invoke(live, refs) // réponse coupée : on garde ce qui est arrivé
            } catch (e: CancellationException) {
                if (live.isNotBlank()) commit?.invoke(live, refs)
                throw e
            } catch (e: Exception) {
                problem = AiProblem(tab, AiFailure.Ai(AiError.SERVER))
            } finally {
                running = null; pending = null; live = ""; job = null
            }
        }
        return true
    }

    /** Discuter : la question est dans [question] ; elle y reste si la demande échoue sans rien donner. */
    fun ask(c: AiCtx): Boolean {
        val q = question.trim()
        if (q.isEmpty() || running != null) return false
        val history = messages.map { Turn(it.user, it.text) }
        pending = q
        val started = launch(AiTab.CHAT, c, q, true, { t, r ->
            messages += AiMsg(true, q, emptyMap()); messages += AiMsg(false, t, r); question = ""
        }) { pages, _ -> client.chat(pages, history + Turn(true, q)) { live += it } }
        if (!started) pending = null
        return started
    }

    private fun show(tab: AiTab, out: AiOut) {
        outputs[tab] = out
        picked.clear(); revealed.clear()
    }

    /** Étudier, Écrire, Maths, Schéma. Écrire porte sur le bloc sélectionné s'il y en a un, sinon sur la page. */
    fun run(act: AiAct, c0: AiCtx): Boolean {
        val tab = act.tab
        val write = tab == AiTab.WRITE
        val c = if (write) c0.copy(scope = AiScope.PAGE) else c0
        val sel = if (write) c.selected else null
        val title = app.getString(act.label)
        val prompt = prompt(act, sel?.second)
        val query = focus.trim()
        fun structured(schema: String, make: (String, Map<Int, AiRef>) -> AiOut?) =
            launch(tab, c, query, true, null) { pages, refs ->
                val out = make(client.json(pages, prompt, schema), refs)
                if (out == null) problem = AiProblem(tab, AiFailure.Unusable) else show(tab, out)
                null
            }
        return when (act) {
            AiAct.CARDS -> structured(CARDS_SCHEMA) { raw, refs -> parseCards(raw).takeIf { it.items.isNotEmpty() }?.let { OutCards(title, it, refs) } }
            AiAct.QUIZ, AiAct.TRUE_FALSE ->
                structured(QUIZ_SCHEMA) { raw, refs -> parseQuiz(raw).takeIf { it.items.isNotEmpty() }?.let { OutQuiz(title, it, refs) } }
            AiAct.OPEN ->
                structured(OPEN_QUESTIONS_SCHEMA) { raw, refs -> parseOpenQuestions(raw).takeIf { it.items.isNotEmpty() }?.let { OutOpen(title, it, refs) } }
            AiAct.PLOT -> structured(PLOT_SCHEMA) { raw, _ -> parsePlot(raw).takeIf { it.curves.isNotEmpty() }?.let { OutPlot(title, it) } }
            AiAct.DIAGRAM -> structured(DIAGRAM_SCHEMA) { raw, _ -> parseDiagram(raw).takeIf { it.nodes.isNotEmpty() }?.let { OutDiagram(it.title.ifBlank { title }, it) } }
            else -> {
                val low = write || act == AiAct.SUMMARY // seuls l'écriture et le résumé n'ont pas besoin de réfléchir longtemps
                launch(tab, c, query, sel == null, { t, r -> show(tab, OutText(title, t, r, sel)) }) { pages, _ ->
                    client.chat(pages, listOf(Turn(true, prompt)), low) { live += it }
                }
            }
        }
    }

    private fun prompt(act: AiAct, selected: String?): String {
        val lang = app.resources.getStringArray(R.array.ai_languages).getOrElse(language) { "anglais" }.lowercase()
        val base = when (act) {
            AiAct.SUMMARY -> "Fais un résumé clair des pages, organisé en Markdown (titres, listes courtes), à relire avant un contrôle. $CORE"
            AiAct.NOTIONS -> "Liste les notions clés des pages : pour chacune, son nom en gras puis une définition courte, avec un exemple si utile. $CORE"
            AiAct.EXERCISES -> "Écris des exercices d'entraînement sur le contenu des pages, de difficulté croissante : pour chacun l'énoncé, puis sa correction détaillée. $CORE"
            AiAct.CARDS -> "Crée des fiches de révision (front : question ou notion, back : réponse concise) qui couvrent les points importants des pages, " +
                "de 8 à 20 selon la quantité de matière. $REF"
            AiAct.QUIZ -> "Crée un QCM de 8 à 15 questions sur les pages : 4 choix par question, une seule bonne réponse. " +
                "answer est l'indice de la bonne réponse dans choices, en comptant à partir de 0 (0 pour le premier choix). why explique en une ou deux phrases. $REF"
            AiAct.TRUE_FALSE -> "Crée 8 à 15 affirmations « vrai ou faux » sur les pages, certaines vraies et d'autres fausses. Chaque question est une affirmation. " +
                "choices vaut toujours exactement [\"Vrai\", \"Faux\"] ; answer est l'indice de la bonne réponse, à partir de 0 (0 si l'affirmation est vraie, 1 si elle est fausse). " +
                "why explique en une ou deux phrases. $REF"
            AiAct.OPEN -> "Crée 6 à 12 questions ouvertes sur les pages, avec pour chacune une réponse modèle concise (answer). $REF"
            AiAct.FIX -> "Corrige l'orthographe, la grammaire et la ponctuation, sans changer le sens ni le style."
            AiAct.REWRITE -> "Réécris pour que ce soit plus clair et mieux écrit, sans changer le sens."
            AiAct.SIMPLIFY -> "Simplifie : phrases courtes, mots courants, même sens, rien d'important perdu."
            AiAct.TRANSLATE -> "Traduis en $lang."
            AiAct.EXPAND -> "Développe : ajoute les explications, détails et exemples utiles, sans inventer de faits."
            AiAct.STRUCTURE -> "Structure : titres, listes et tableaux si utile, sans rien perdre ni ajouter."
            AiAct.RECOGNIZE -> "Recopie fidèlement les formules, équations et calculs des pages (écriture manuscrite comprise), un par ligne, " +
                "en caractères Unicode simples, sans les résoudre. Note [illisible] ce qui ne se lit pas."
            AiAct.SOLVE -> "Résous les exercices et calculs des pages, étape par étape, avec le résultat final en gras. $CORE"
            AiAct.EXPLAIN -> "Explique pas à pas la méthode et les formules des pages, avec un exemple chiffré si utile. $CORE"
            AiAct.ERRORS -> "Vérifie les calculs et raisonnements écrits sur les pages. Liste chaque erreur : où elle est, pourquoi, et la correction. " +
                "Si tout est juste, dis-le. $CORE"
            AiAct.PLOT -> "Donne les courbes à tracer pour les fonctions des pages (ou, à défaut, celles des précisions) : 6 au plus, chacune avec label et expression en x. " +
                "Syntaxe de l'expression : + - * / ^, parenthèses, moins unaire, 2x pour 2·x, fonctions sin cos tan asin acos atan exp ln log sqrt abs, constantes pi et e ; " +
                "pas de LaTeX, pas de « y = », pas de « f(x) = ». xMin et xMax encadrent la partie utile de la courbe."
            AiAct.DIAGRAM -> "Fais un schéma du contenu des pages : title, nodes (id court et unique, label de moins de 40 caractères), " +
                "edges (from et to sont des ids de nodes, label éventuellement vide). 4 à 15 nœuds, flèches dans le sens logique. Le schéma doit rester lisible."
        }
        val extra = focus.trim().takeIf { it.isNotEmpty() }?.let { "\nPrécisions de l'utilisateur : $it" }.orEmpty()
        return when {
            selected != null -> "$base$extra\nTexte à traiter :\n<<<\n$selected\n>>>\nRéponds uniquement par le texte obtenu, en texte brut sans Markdown, sans commentaire ni guillemets."
            act.tab == AiTab.WRITE -> "$base$extra\nApplique cela à tout le texte de la page (l'écriture manuscrite se lit sur l'image). " +
                "Réponds par le texte obtenu, en Markdown simple, sans commentaire autour."
            else -> "$base$extra"
        }
    }

    /** Pages de carnet qui rendent [out], sans rien enregistrer ; à appeler hors du fil principal. */
    fun pagesOf(out: AiOut): List<Page> {
        val labels: RefLabel = { r -> out.refs[r]?.label ?: app.getString(R.string.ai_ref_unknown) }
        return when (out) {
            is OutText -> PageMaker.document(out.title, out.text, height, labels)
            is OutCards -> PageMaker.cards(out.cards, out.title, height, labels)
            is OutQuiz -> PageMaker.quiz(out.quiz, out.title, height, labels)
            is OutOpen -> PageMaker.openQuestions(out.open, out.title, height, labels)
            is OutPlot -> PageMaker.plot(out.plot, out.title, height)
            is OutDiagram -> PageMaker.diagram(out.diagram, height)
        }
    }

    private companion object {
        const val CONSENT = "consent"
        const val CORE = "Appuie-toi sur les pages fournies, pas sur autre chose. Donne la longueur utile : complet, sans délayage, sans introduction ni conclusion inutiles. " +
            "Cite les pages utilisées avec [[p<n>]]."
        const val REF = "ref est le numéro n de l'étiquette [p<n>] de la page d'où vient l'élément, 0 si aucune. " +
            "Appuie-toi sur les pages fournies, pas sur autre chose ; formules en caractères Unicode simples."
    }
}
