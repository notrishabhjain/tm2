package com.taskmind.ai

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A reasoning model on an OpenAI-compatible endpoint (NVIDIA's hosted
 * Nemotron, for one) used to fail every capture with
 * "model output was not JSON: null". These drive the real client against
 * scripted replies.
 */
class LlmReasoningTest {

    private class Script(val replies: List<Pair<Int, String>>) : Interceptor {
        val bodies = mutableListOf<String>()
        override fun intercept(chain: Interceptor.Chain): Response {
            val buf = Buffer()
            chain.request().body?.writeTo(buf)
            bodies += buf.readUtf8()
            val (code, body) = replies[minOf(bodies.size - 1, replies.size - 1)]
            return Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("x")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private val nemotron = LlmClient.Config(
        "https://integrate.api.nvidia.com/v1", "key", "nvidia/nemotron-3.5-super-vl-120b-a12b",
    )
    private val plain = LlmClient.Config("https://api.openai.com/v1", "key", "gpt-4o-mini")

    private val answer = """{"choices":[{"finish_reason":"stop","message":{"content":"{\"isTask\":false}"}}]}"""
    private val nullContent =
        """{"choices":[{"finish_reason":"length","message":{"content":null,"reasoning_content":"thinking..."}}]}"""

    private fun ask(script: Script, config: LlmClient.Config, maxTokens: Int = 800) =
        runBlocking { LlmClient(OkHttpClient.Builder().addInterceptor(script).build()).complete(config, "s", "u", maxTokens) }

    @Test fun `a thinking model is asked not to think, in the first request`() {
        val script = Script(listOf(200 to answer))
        val r = ask(script, nemotron)
        assertTrue(r is AiResult.Ok)
        assertEquals(1, script.bodies.size)
        assertTrue(script.bodies[0], script.bodies[0].contains("\"chat_template_kwargs\":{\"enable_thinking\":false}"))
        assertTrue(script.bodies[0].contains("\"max_tokens\":800"))
    }

    @Test fun `an ordinary model is sent exactly what it was before`() {
        val script = Script(listOf(200 to answer))
        ask(script, plain)
        assertFalse(script.bodies[0].contains("chat_template_kwargs"))
        assertFalse(script.bodies[0].contains("reasoning_effort"))
    }

    @Test fun `a provider that rejects the thinking switch is asked again without it`() {
        val script = Script(
            listOf(
                400 to """{"error":{"message":"Extra inputs are not permitted: chat_template_kwargs"}}""",
                200 to answer,
            ),
        )
        val r = ask(script, nemotron)
        assertTrue(r is AiResult.Ok)
        assertEquals(2, script.bodies.size)
        assertFalse(script.bodies[1].contains("chat_template_kwargs"))
    }

    @Test fun `a null answer is retried once with more room, then succeeds`() {
        val script = Script(listOf(200 to nullContent, 200 to answer))
        val r = ask(script, nemotron)
        assertTrue(r is AiResult.Ok)
        assertEquals(2, script.bodies.size)
        assertTrue(script.bodies[1], script.bodies[1].contains("\"max_tokens\":4096"))
    }

    @Test fun `a model that keeps sending nothing fails with a clear message, never the word null`() {
        val script = Script(listOf(200 to nullContent))
        val r = ask(script, nemotron)
        assertTrue(r is AiResult.BadResponse)
        val message = (r as AiResult.BadResponse).message
        assertTrue(message, message.startsWith("the model sent no answer"))
        assertTrue(message, message.contains("thinking"))
        assertFalse(message, message.contains("not JSON"))
        assertEquals(2, script.bodies.size)
    }

    @Test fun `the JSON-mode retry still works alongside the thinking switch`() {
        val script = Script(
            listOf(
                400 to """{"error":{"message":"response_format is not supported"}}""",
                200 to answer,
            ),
        )
        assertTrue(ask(script, nemotron) is AiResult.Ok)
        assertFalse(script.bodies[1].contains("response_format"))
        assertTrue(script.bodies[1].contains("chat_template_kwargs"))
    }

    @Test fun `an answer filed under reasoning is accepted`() {
        val body = """{"choices":[{"finish_reason":"stop","message":{"content":null,"reasoning":"{\"isTask\":false}"}}]}"""
        val r = ask(Script(listOf(200 to body)), nemotron)
        assertTrue(r is AiResult.Ok && r.value.content == """{"isTask":false}""")
    }

    private val cut = """{"choices":[{"finish_reason":"length","message":{"content":"{\"reasoning\": \"Keshav shares a Work Order PDF in a group; nobody is asked to act, so it is an information share"}}]}"""

    @Test fun `a JSON answer cut off at the limit is asked again with room`() {
        val script = Script(listOf(200 to cut, 200 to answer))
        val r = ask(script, nemotron)
        assertTrue(r.toString(), r is AiResult.Ok)
        assertEquals(2, script.bodies.size)
        assertTrue(script.bodies[1], script.bodies[1].contains("\"max_tokens\":4096"))
    }

    @Test fun `a JSON answer cut off twice says so plainly`() {
        val script = Script(listOf(200 to cut))
        val r = ask(script, plain)
        assertTrue(r is AiResult.BadResponse)
        assertTrue((r as AiResult.BadResponse).message, r.message.startsWith(com.taskmind.core.ReasoningModels.CUT_OFF))
        assertEquals(2, script.bodies.size)
    }

    @Test fun `a complete answer that stopped for length is still used`() {
        val whole = """{"choices":[{"finish_reason":"length","message":{"content":"{\"isTask\":false}"}}]}"""
        val script = Script(listOf(200 to whole))
        assertTrue(ask(script, plain) is AiResult.Ok)
        assertEquals(1, script.bodies.size)
    }
}
