package com.example

import com.example.data.AiCompanions
import com.example.data.AiException
import com.example.data.ChatMessage
import com.example.data.GeminiClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GeminiClientTest {
    private val companion = AiCompanions.all.first()
    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
    }

    @After fun tearDown() {
        server.shutdown()
    }

    private fun client(key: String = "test-key") = GeminiClient(key, endpoint = server.url("/gen").toString())

    private fun msg(role: String, text: String) = ChatMessage(companionId = companion.id, role = role, text = text)

    @Test fun requestStartsWithUserTurnAndCarriesSystemPrompt() {
        val json = JSONObject(
            GeminiClient.buildRequest(
                companion,
                listOf(msg("model", "greeting"), msg("user", "hi"), msg("model", "hello"), msg("user", "bye"))
            )
        )
        val contents = json.getJSONArray("contents")
        assertEquals(3, contents.length())
        assertEquals("user", contents.getJSONObject(0).getString("role"))
        val prompt = json.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(prompt.contains("You are an AI, not a human") || prompt.contains("an AI, not a human"))
    }

    @Test fun historyIsCapped() {
        val many = (1..60).map { msg(if (it % 2 == 1) "user" else "model", "m$it") }
        val contents = JSONObject(GeminiClient.buildRequest(companion, many)).getJSONArray("contents")
        assertTrue(contents.length() <= GeminiClient.HISTORY_LIMIT)
    }

    @Test fun parseReplyJoinsPartsAndHandlesMissingCandidates() {
        val ok = """{"candidates":[{"content":{"parts":[{"text":"Hello "},{"text":"there"}]}}]}"""
        assertEquals("Hello there", GeminiClient.parseReply(ok))
        assertNull(GeminiClient.parseReply("""{"promptFeedback":{"blockReason":"SAFETY"}}"""))
        assertNull(GeminiClient.parseReply("""{"candidates":[{"finishReason":"SAFETY"}]}"""))
    }

    @Test fun unconfiguredKeyFailsWithoutNetwork() = runBlocking {
        listOf("", GeminiClient.PLACEHOLDER_KEY).forEach {
            val r = client(it).reply(companion, listOf(msg("user", "hi")))
            assertEquals(AiException.Kind.NOT_CONFIGURED, (r.exceptionOrNull() as AiException).kind)
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun successfulReplySendsKeyInHeaderNotUrl() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[{"text":"Hi!"}]}}]}"""))
        val r = client().reply(companion, listOf(msg("user", "hi")))
        assertEquals("Hi!", r.getOrNull())
        val req = server.takeRequest()
        assertEquals("test-key", req.getHeader("x-goog-api-key"))
        assertFalse(req.path!!.contains("test-key"))
    }

    @Test fun mapsHttpFailures() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setBody("""{"promptFeedback":{"blockReason":"SAFETY"}}"""))
        val kinds = (1..3).map {
            (client().reply(companion, listOf(msg("user", "hi"))).exceptionOrNull() as AiException).kind
        }
        assertEquals(
            listOf(AiException.Kind.RATE_LIMITED, AiException.Kind.SERVICE, AiException.Kind.REJECTED),
            kinds
        )
    }

    @Test fun networkFailureIsReported() = runBlocking {
        val dead = GeminiClient("k", endpoint = "http://127.0.0.1:1/gen")
        val r = dead.reply(companion, listOf(msg("user", "hi")))
        assertEquals(AiException.Kind.NETWORK, (r.exceptionOrNull() as AiException).kind)
    }
}
