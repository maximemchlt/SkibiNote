package fr.plumier.notes.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull

/** [ref] : numéro court de la page citée par le modèle ; 0 = aucune. */
@Serializable data class Card(val front: String, val back: String, val ref: Int = 0)
@Serializable data class Cards(val items: List<Card>)

/** QCM : [answer] est l'indice (depuis 0) de la bonne réponse dans [choices]. Vrai ou faux = deux choix. */
@Serializable data class QuizItem(val question: String, val choices: List<String>, val answer: Int, val why: String = "", val ref: Int = 0)
@Serializable data class Quiz(val items: List<QuizItem>)

@Serializable data class OpenItem(val question: String, val answer: String, val ref: Int = 0)
@Serializable data class OpenQuestions(val items: List<OpenItem>)

@Serializable data class Curve(val label: String = "", val expression: String)
@Serializable data class Plot(val curves: List<Curve>, val xMin: Double = -10.0, val xMax: Double = 10.0)

@Serializable data class DiagramNode(val id: String, val label: String)
@Serializable data class DiagramEdge(val from: String, val to: String, val label: String = "")
@Serializable data class Diagram(val title: String = "", val nodes: List<DiagramNode>, val edges: List<DiagramEdge>)

// Schémas pour les sorties structurées de l'API : additionalProperties false, tout dans required, ni minimum, maximum ni pattern.
private const val STR = """{"type":"string"}"""
private const val INT = """{"type":"integer"}"""
private const val NUM = """{"type":"number"}"""
private fun arr(item: String) = """{"type":"array","items":$item}"""
private fun obj(vararg p: Pair<String, String>) =
    """{"type":"object","properties":{${p.joinToString(",") { "\"${it.first}\":${it.second}" }}},""" +
        """"required":[${p.joinToString(",") { "\"${it.first}\"" }}],"additionalProperties":false}"""

val CARDS_SCHEMA = obj("items" to arr(obj("front" to STR, "back" to STR, "ref" to INT)))
val QUIZ_SCHEMA = obj("items" to arr(obj("question" to STR, "choices" to arr(STR), "answer" to INT, "why" to STR, "ref" to INT)))
val OPEN_QUESTIONS_SCHEMA = obj("items" to arr(obj("question" to STR, "answer" to STR, "ref" to INT)))
val PLOT_SCHEMA = obj("curves" to arr(obj("label" to STR, "expression" to STR)), "xMin" to NUM, "xMax" to NUM)
val DIAGRAM_SCHEMA = obj(
    "title" to STR,
    "nodes" to arr(obj("id" to STR, "label" to STR)),
    "edges" to arr(obj("from" to STR, "to" to STR, "label" to STR)),
)

private val lenient = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

/** Objet JSON de la réponse, en ignorant tout ce qui entoure les accolades ; null si illisible. */
private fun root(json: String): JsonObject? {
    val a = json.indexOf('{'); val b = json.lastIndexOf('}')
    if (a < 0 || b <= a) return null
    return runCatching { lenient.parseToJsonElement(json.substring(a, b + 1)) as? JsonObject }.getOrNull()
}

/** Éléments décodables du tableau [key] ; ceux qui ne le sont pas sont ignorés. */
private inline fun <reified T> JsonObject.list(key: String): List<T> =
    (this[key] as? JsonArray)?.mapNotNull { runCatching { lenient.decodeFromJsonElement<T>(it) }.getOrNull() }.orEmpty()

private fun JsonObject.number(key: String, default: Double) = (this[key] as? JsonPrimitive)?.doubleOrNull ?: default

/** Les parse* ne lèvent rien : une réponse illisible donne un résultat vide, un élément incohérent est ignoré. */
fun parseCards(json: String) = Cards(
    root(json)?.list<Card>("items").orEmpty().filter { it.front.isNotBlank() && it.back.isNotBlank() },
)

/** Ignore les questions sans 2 à 10 choix non vides ou dont la réponse n'est pas l'un des choix. */
fun parseQuiz(json: String) = Quiz(
    root(json)?.list<QuizItem>("items").orEmpty().filter {
        it.question.isNotBlank() && it.choices.size in 2..10 && it.choices.all { c -> c.isNotBlank() } && it.answer in it.choices.indices
    },
)

fun parseOpenQuestions(json: String) = OpenQuestions(
    root(json)?.list<OpenItem>("items").orEmpty().filter { it.question.isNotBlank() && it.answer.isNotBlank() },
)

fun parsePlot(json: String): Plot {
    val r = root(json) ?: return Plot(emptyList())
    return Plot(
        r.list<Curve>("curves").filter { it.expression.isNotBlank() },
        r.number("xMin", -10.0), r.number("xMax", 10.0),
    )
}

/** Ignore les nœuds sans id ou sans libellé, les ids en double, et les liens vers un nœud absent ou d'un nœud vers lui-même. */
fun parseDiagram(json: String): Diagram {
    val r = root(json) ?: return Diagram("", emptyList(), emptyList())
    val nodes = r.list<DiagramNode>("nodes").filter { it.id.isNotBlank() && it.label.isNotBlank() }.distinctBy { it.id }
    val ids = nodes.map { it.id }.toSet()
    val edges = r.list<DiagramEdge>("edges").filter { it.from != it.to && it.from in ids && it.to in ids }.distinct()
    return Diagram((r["title"] as? JsonPrimitive)?.contentOrNull.orEmpty(), nodes, edges)
}
