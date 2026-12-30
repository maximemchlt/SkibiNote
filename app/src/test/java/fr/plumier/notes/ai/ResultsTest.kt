package fr.plumier.notes.ai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultsTest {
    @Test fun cardsSkipIncompleteOnes() {
        val c = parseCards("""{"items":[{"front":"a","back":"b","ref":2},{"front":"","back":"x","ref":1},{"front":"c"},{"front":"d","back":"e","ref":0,"extra":1}]}""")
        assertEquals(listOf("a", "d"), c.items.map { it.front })
        assertEquals(2, c.items[0].ref)
    }

    @Test fun quizSkipsAnswerOutsideChoices() {
        val q = parseQuiz(
            """{"items":[
            {"question":"ok","choices":["a","b"],"answer":1,"why":"w","ref":1},
            {"question":"hors","choices":["a","b"],"answer":2,"why":"","ref":0},
            {"question":"neg","choices":["a","b"],"answer":-1,"why":"","ref":0},
            {"question":"un seul","choices":["a"],"answer":0,"why":"","ref":0}]}""",
        )
        assertEquals(listOf("ok"), q.items.map { it.question })
    }

    @Test fun diagramSkipsEdgesToMissingNodesAndDuplicates() {
        val d = parseDiagram(
            """{"title":"T","nodes":[{"id":"a","label":"A"},{"id":"a","label":"A bis"},{"id":"b","label":"B"},{"id":"","label":"x"}],
            "edges":[{"from":"a","to":"b","label":"l"},{"from":"a","to":"zz","label":""},{"from":"b","to":"b","label":""}]}""",
        )
        assertEquals("T", d.title)
        assertEquals(listOf("a", "b"), d.nodes.map { it.id })
        assertEquals(1, d.edges.size)
    }

    @Test fun plotReadsRange() {
        val p = parsePlot("""{"curves":[{"label":"f","expression":"x^2"},{"label":"","expression":" "}],"xMin":-3,"xMax":4.5}""")
        assertEquals(1, p.curves.size)
        assertEquals(-3.0, p.xMin, 0.0)
        assertEquals(4.5, p.xMax, 0.0)
    }

    @Test fun unreadableAnswerGivesEmptyResults() {
        assertTrue(parseCards("n'importe quoi").items.isEmpty())
        assertTrue(parseQuiz("").items.isEmpty())
        assertTrue(parseOpenQuestions("{").items.isEmpty())
        assertTrue(parsePlot("[]").curves.isEmpty())
        assertTrue(parseDiagram("null").nodes.isEmpty())
    }

    @Test fun jsonInsideFencesIsAccepted() {
        assertEquals(1, parseOpenQuestions("```json\n{\"items\":[{\"question\":\"q\",\"answer\":\"r\",\"ref\":1}]}\n```").items.size)
    }

    // Contraintes des sorties structurées : additionalProperties false, tout dans required, rien de minimum, maximum ni pattern.
    private fun check(e: JsonElement) {
        when (e) {
            is JsonObject -> {
                if (e["type"]?.let { it is kotlinx.serialization.json.JsonPrimitive && it.content == "object" } == true) {
                    assertEquals("false", e["additionalProperties"].toString())
                    val props = (e["properties"] as JsonObject).keys
                    assertEquals(props, e["required"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet())
                }
                for (bad in listOf("minimum", "maximum", "pattern", "minLength", "maxLength", "minItems", "maxItems")) assertTrue(bad, bad !in e)
                e.values.forEach { check(it) }
            }
            is JsonArray -> e.forEach { check(it) }
            else -> {}
        }
    }

    @Test fun schemasFitStructuredOutputs() {
        for (s in listOf(CARDS_SCHEMA, QUIZ_SCHEMA, OPEN_QUESTIONS_SCHEMA, PLOT_SCHEMA, DIAGRAM_SCHEMA)) check(Json.parseToJsonElement(s))
    }

    @Test fun schemasListEveryResultField() {
        val keys = (Json.parseToJsonElement(DIAGRAM_SCHEMA) as JsonObject)["properties"] as JsonObject
        assertEquals(setOf("title", "nodes", "edges"), keys.keys)
        val plot = (Json.parseToJsonElement(PLOT_SCHEMA) as JsonObject)["properties"] as JsonObject
        assertEquals(setOf("curves", "xMin", "xMax"), plot.keys)
    }
}
