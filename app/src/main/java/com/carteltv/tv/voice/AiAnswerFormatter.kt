package com.carteltv.tv.voice

import com.carteltv.tv.data.preferences.AppPreferences
import com.carteltv.tv.data.xtream.LimitedInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * AI answers for the assistant. A Google AI Studio key from settings is asked first through
 * Gemini's OpenAI-compatible endpoint; the keyless providers stay behind it so a box without a
 * key still answers. [ask] returns null when every provider fails and callers use their own path.
 */
internal object AiAnswerFormatter {
    private const val TIMEOUT_MS = 15_000
    private const val MAX_REPLY_BYTES = 2L * 1024 * 1024

    private const val GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
    private const val GEMINI_MODEL = "gemini-2.5-flash"

    // Both endpoints accept fully anonymous requests: no key, no token, no header.
    // llm7 models must stay in its free "turbo" tier — anything else answers pro_access_required.
    private val keyless =
        listOf(
            Provider("https://text.pollinations.ai/openai", "openai"), // anonymous tier: gpt-oss-20b
            Provider("https://api.llm7.io/v1/chat/completions", "DeepSeek-V4-Flash-0731"),
            Provider("https://api.llm7.io/v1/chat/completions", "gpt-oss:20b"),
        )

    private data class Provider(
        val url: String,
        val model: String,
        val key: String? = null,
    )

    private const val SYSTEM_PROMPT =
        "You are Cartel, the voice assistant of a smart TV launcher. " +
            "Answer in one or two short sentences, plain text only — no markdown, no lists. " +
            "The answer is shown on a TV overlay and may be read aloud."

    /** Asks the AI [question]; null when every provider is unreachable, rate limited or returned nothing. */
    suspend fun ask(question: String): String? =
        withContext(Dispatchers.IO) {
            for (provider in providers()) {
                val answer = runCatching { post(provider, question) }.getOrNull()
                if (answer != null) return@withContext answer
            }
            null
        }

    private fun providers(): List<Provider> {
        val key = AppPreferences.general.aiKey.trim()
        return if (key.isBlank()) keyless else listOf(Provider(GEMINI_URL, GEMINI_MODEL, key)) + keyless
    }

    private fun post(
        provider: Provider,
        question: String,
    ): String? {
        val body =
            buildString {
                append("{\"model\":").append(JsonPrimitive(provider.model)).append(",\"messages\":[")
                append("{\"role\":\"system\",\"content\":").append(JsonPrimitive(SYSTEM_PROMPT)).append("},")
                append("{\"role\":\"user\",\"content\":").append(JsonPrimitive(question)).append("}]}")
            }
        val conn =
            (URL(provider.url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                provider.key?.let { setRequestProperty("Authorization", "Bearer $it") }
            }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val text = readReply(conn.inputStream)
            return parseContent(text)
        } finally {
            conn.disconnect()
        }
    }

    /** `choices[0].message.content`, null when the reply is not that shape or the content is blank. */
    private fun parseContent(json: String): String? =
        runCatching {
            Json
                .parseToJsonElement(json)
                .jsonObject["choices"]
                ?.jsonArray
                ?.firstOrNull()
                ?.jsonObject
                ?.get("message")
                ?.jsonObject
                ?.get("content")
                ?.jsonPrimitive
                ?.contentOrNull
        }.getOrNull()?.takeIf { it.isNotBlank() }

    /** The reply body, cut off (so refused) past [MAX_REPLY_BYTES]: an endpoint that answers with a stream is not read to EOF. */
    private fun readReply(stream: InputStream): String = LimitedInputStream(stream, MAX_REPLY_BYTES).bufferedReader().use { it.readText() }
}
