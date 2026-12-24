package com.taskmind.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "bad response: model output was not JSON: null" - a reasoning model sent
 * `"content": null` after spending its output limit thinking, and the JSON null
 * was read as the text "null". These pin the right behaviour.
 */
class ReasoningReplyTest {

    private fun reply(message: String, finish: String = "stop") =
        """{"choices":[{"index":0,"finish_reason":"$finish","message":{"role":"assistant",$message}}]}"""

    @Test fun `content null is no answer, not the text null`() {
        val r = LlmJson.chatReply(reply(""""content":null"""))!!
        assertNull(r.content)
        assertNull(LlmJson.chatReply(reply(""""content":null"""))?.content)
    }

    @Test fun `a thinking model that ran out of room reports why`() {
        val r = LlmJson.chatReply(reply(""""content":null,"reasoning_content":"Let me think about this message..."""", "length"))!!
        assertNull(r.content)
        assertEquals("length", r.finishReason)
        assertTrue(r.reasoning!!.startsWith("Let me think"))
    }

    @Test fun `an empty or blank answer is no answer`() {
        assertNull(LlmJson.chatReply(reply(""""content":""""))?.content)
        assertNull(LlmJson.chatReply(reply(""""content":"   \n""""))?.content)
    }

    @Test fun `a real answer is returned and the thinking is kept apart`() {
        val r = LlmJson.chatReply(reply(""""content":"{\"isTask\":false}","reasoning_content":"hmm""""))!!
        assertEquals("""{"isTask":false}""", r.content)
        assertEquals("hmm", r.reasoning)
    }

    @Test fun `a whole JSON answer filed under reasoning is used when content is empty`() {
        val r = LlmJson.chatReply(reply(""""content":null,"reasoning":"{\"isTask\":false,\"reasoning\":\"x\"}""""))!!
        assertEquals("""{"isTask":false,"reasoning":"x"}""", r.content)
    }

    @Test fun `thinking prose is never taken for the answer`() {
        assertNull(LlmJson.chatReply(reply(""""content":null,"reasoning":"The user wants JSON like {\"isTask\": ...} so I will"""))?.content)
    }

    @Test fun `a body that is not a chat reply is null`() {
        assertNull(LlmJson.chatReply("""{"error":"nope"}"""))
        assertNull(LlmJson.chatReply("not json"))
    }

    // -- asking the model not to think ---------------------------------------

    @Test fun `nemotron and qwen3 are asked to switch thinking off`() {
        val extras = ReasoningModels.requestExtras("nvidia/nemotron-3.5-super-vl-120b-a12b")
        val kwargs = extras["chat_template_kwargs"] as JsonObject
        assertEquals(JsonPrimitive(false), kwargs["enable_thinking"])
        assertTrue(ReasoningModels.requestExtras("qwen/qwen3-235b").containsKey("chat_template_kwargs"))
    }

    @Test fun `open-weight openai models are asked for low effort`() {
        assertEquals(JsonPrimitive("low"), ReasoningModels.requestExtras("openai/gpt-oss-120b")["reasoning_effort"])
    }

    @Test fun `ordinary models are sent nothing extra`() {
        listOf("gpt-4o-mini", "meta/llama-3.3-70b-instruct", "google/gemini-2.0-flash", "mistral-small")
            .forEach { assertTrue(it, ReasoningModels.requestExtras(it).isEmpty()) }
    }

    @Test fun `a provider's complaint about the extras is recognised`() {
        assertTrue(ReasoningModels.complainsAboutExtras("Extra inputs are not permitted: chat_template_kwargs"))
        assertTrue(ReasoningModels.complainsAboutExtras("Unknown parameter: 'reasoning_effort'"))
        assertFalse(ReasoningModels.complainsAboutExtras("Invalid API key"))
    }

    @Test fun `a thinking model that cannot be switched off gets room to think`() {
        assertEquals(4096, ReasoningModels.budget("deepseek-ai/deepseek-r1", 800, thinkingOff = false))
        assertEquals(800, ReasoningModels.budget("nvidia/nemotron-3.5-super-vl-120b-a12b", 800, thinkingOff = true))
        assertEquals(800, ReasoningModels.budget("gpt-4o-mini", 800, thinkingOff = false))
    }

    @Test fun `the no-answer message says what happened and what to do`() {
        val m = ReasoningModels.noAnswer("length", hadReasoning = true)
        assertTrue(m.startsWith(ReasoningModels.NO_ANSWER))
        assertTrue(m.contains("thinking"))
        assertTrue(m.contains("non-reasoning"))
        assertFalse(m.contains("not JSON"))
    }
}
