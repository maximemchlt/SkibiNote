package fr.plumier.notes.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiTest {
    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun bodyPutsPagesFirstThenHistoryThenQuestion() {
        val pages = listOf(AiPage(3, "Maths", 4, "x²", byteArrayOf(1, 2, 3)), AiPage(4, "Maths", 5, "", null))
        val o = obj(Gemini.body(pages, listOf(Turn(true, "q1"), Turn(false, "r1")), "q2", null, true, 16000))
        val input = o["input"]!!.jsonArray
        assertEquals(5, input.size)
        assertTrue(input[0].jsonObject["text"]!!.jsonPrimitive.content.startsWith("[p3] Carnet « Maths », page 4\nx²"))
        assertEquals("image", input[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("AQID", input[1].jsonObject["data"]!!.jsonPrimitive.content)
        assertEquals("[p4] Carnet « Maths », page 5", input[2].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("Échange précédent :\nUtilisateur : q1\nAssistant : r1", input[3].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("q2", input[4].jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test fun bodySettings() {
        val o = obj(Gemini.body(emptyList(), emptyList(), "q", null, true, 16000))
        assertEquals(false, o["store"]!!.jsonPrimitive.boolean)
        assertEquals(true, o["stream"]!!.jsonPrimitive.boolean)
        assertEquals("low", o["generation_config"]!!.jsonObject["thinking_level"]!!.jsonPrimitive.content)
        assertEquals(16000, o["generation_config"]!!.jsonObject["max_output_tokens"]!!.jsonPrimitive.int)
        assertNull(o["response_format"])
        assertNull(o["temperature"])
        assertEquals("high", obj(Gemini.body(emptyList(), emptyList(), "q", null, false, 1))["generation_config"]!!.jsonObject["thinking_level"]!!.jsonPrimitive.content)
    }

    @Test fun bodyWithSchema() {
        val o = obj(Gemini.body(emptyList(), emptyList(), "q", """{"type":"object","properties":{}}""", false, 32000))
        val f = o["response_format"]!!.jsonObject
        assertEquals("application/json", f["mime_type"]!!.jsonPrimitive.content)
        assertEquals("object", f["schema"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test fun eventText() {
        val e = Gemini.event("""{"index":0,"delta":{"type":"text","text":"Bonjour"},"event_type":"step.delta"}""")
        assertEquals("Bonjour", (e as Gemini.Event.Text).text)
    }

    @Test fun eventIgnoresThoughtsAndUnknown() {
        assertNull(Gemini.event("""{"delta":{"type":"thought_summary","content":{"type":"text","text":"x"}},"event_type":"step.delta"}"""))
        assertNull(Gemini.event("""{"delta":{"type":"thought_signature","signature":"s"},"event_type":"step.delta"}"""))
        assertNull(Gemini.event("""{"event_type":"step.start","index":0}"""))
        assertNull(Gemini.event("pas du json"))
    }

    @Test fun eventDoneAndFail() {
        assertEquals("incomplete", (Gemini.event("""{"event_type":"interaction.completed","interaction":{"status":"incomplete"}}""") as Gemini.Event.Done).status)
        assertEquals("completed", (Gemini.event("""{"event_type":"interaction.completed"}""") as Gemini.Event.Done).status)
        val f = Gemini.event("""{"event_type":"error","error":{"code":"gateway_timeout","message":"m"}}""") as Gemini.Event.Fail
        assertEquals("gateway_timeout", f.code)
    }

    @Test fun finish() {
        assertNull(Gemini.finish("completed"))
        assertEquals(AiError.CUT, Gemini.finish("incomplete"))
        assertEquals(AiError.SERVER, Gemini.finish("failed"))
    }

    @Test fun httpErrors() {
        fun e(http: Int, code: String, msg: String = "") = Gemini.error(http, """{"error":{"code":"$code","message":"$msg"}}""")
        assertEquals(AiError.BAD_KEY, e(401, "authentication"))
        assertEquals(AiError.BAD_KEY, e(403, "permission_denied", "denied"))
        assertEquals(AiError.NO_CREDIT, e(403, "permission_denied", "Billing must be enabled"))
        assertEquals(AiError.NO_CREDIT, e(402, "payment_required"))
        assertEquals(AiError.NO_CREDIT, e(400, "failed_precondition"))
        assertEquals(AiError.QUOTA, e(429, "quota_exceeded"))
        assertEquals(AiError.RATE, e(429, "rate_limit_exceeded"))
        assertEquals(AiError.RATE, e(429, "too_many_requests"))
        assertEquals(AiError.TOO_LARGE, e(413, "request_too_large"))
        assertEquals(AiError.TOO_LARGE, e(400, "invalid_request", "The request is too large"))
        assertEquals(AiError.REFUSED, e(400, "safety"))
        assertEquals(AiError.SERVER, e(500, "api_error"))
        assertEquals(AiError.OVERLOADED, e(503, "service_unavailable"))
        assertEquals(AiError.TIMEOUT, e(504, "deadline_exceeded", "The request took too long"))
        assertEquals(AiError.TIMEOUT, e(504, "gateway_timeout"))
        assertEquals(AiError.MODEL, e(404, "model_not_found"))
        assertEquals(AiError.MODEL, e(404, "not_found"))
        assertEquals(AiError.BAD_REQUEST, e(400, "invalid_request"))
        assertEquals(AiError.BAD_REQUEST, e(400, "parameter_unknown"))
    }

    @Test fun unreadableBodyFallsBackOnStatus() {
        assertEquals(AiError.BAD_KEY, Gemini.error(401, "<html>"))
        assertEquals(AiError.RATE, Gemini.error(429, null))
        assertEquals(AiError.TOO_LARGE, Gemini.error(413, ""))
        assertEquals(AiError.BAD_REQUEST, Gemini.error(400, "<html>"))
        assertEquals(AiError.MODEL, Gemini.error(404, ""))
        assertEquals(AiError.TIMEOUT, Gemini.error(408, null))
        assertEquals(AiError.OVERLOADED, Gemini.error(503, "<html>"))
        assertEquals(AiError.SERVER, Gemini.error(500, "{"))
    }

    @Test fun streamErrors() {
        assertEquals(AiError.TIMEOUT, Gemini.error(0, "gateway_timeout", "Deadline expired"))
        assertEquals(AiError.OVERLOADED, Gemini.error(0, "service_unavailable", null))
        assertEquals(AiError.MODEL, Gemini.error(0, "model_not_found", null))
        assertEquals(AiError.BAD_REQUEST, Gemini.error(0, "invalid_request", null))
        assertEquals(AiError.QUOTA, Gemini.error(0, "quota_exceeded", null))
        assertEquals(AiError.SERVER, Gemini.error(0, "api_error", null))
        assertEquals(AiError.SERVER, Gemini.error(0, null, null))
        assertEquals(AiError.REFUSED, Gemini.error(0, "recitation", null))
        assertEquals(AiError.RATE, Gemini.error(0, "rate_limit_exceeded", null))
    }

    @Test fun retriesOnlyTransientErrors() {
        for (http in listOf(408, 500, 503, 504)) assertTrue(Gemini.transient(http, null))
        for (http in listOf(400, 401, 402, 403, 404, 429)) assertFalse(Gemini.transient(http, "api_error"))
        for (code in listOf("api_error", "service_unavailable", "deadline_exceeded", "gateway_timeout")) assertTrue(Gemini.transient(0, code))
        assertFalse(Gemini.transient(0, "quota_exceeded"))
        assertFalse(Gemini.transient(0, null))
        assertEquals(listOf(1000L, 2000L, 4000L, null), (0..3).map { Gemini.retryWait(it) })
        assertEquals(setOf(AiError.OVERLOADED, AiError.MODEL), AiError.entries.filter { Gemini.useFallback(it) }.toSet())
    }

    @Test fun fallbackBodyChangesOnlyTheModel() {
        val body = Gemini.body(emptyList(), emptyList(), "\"model\":\"gemini-4-hydrogen\"", null, true, 10)
        val o = obj(Gemini.fallbackBody(body))
        assertEquals(Gemini.FALLBACK_MODEL, o["model"]!!.jsonPrimitive.content)
        assertEquals(obj(body)["input"], o["input"])
    }

    @Test fun detailNeverCarriesFreeText() {
        assertEquals("HTTP 503, service_unavailable", Gemini.detail(503, "service_unavailable"))
        assertEquals("gateway_timeout", Gemini.detail(0, "gateway_timeout"))
        assertEquals("HTTP 400", Gemini.detail(400, "Clé AIza refusée"))
        assertNull(Gemini.detail(0, "a".repeat(41)))
        val e = Gemini.failure(429, """{"error":{"code":"quota_exceeded","message":"secret"}}""")
        assertEquals("HTTP 429, quota_exceeded", e.detail)
        assertNull(e.message)
        assertTrue(Gemini.failure(0, "api_error", null, partial = true).partial)
    }
}
