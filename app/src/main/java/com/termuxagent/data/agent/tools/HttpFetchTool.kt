package com.termuxagent.data.agent.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Perform HTTP requests. This is the agent's window to the open internet —
 * fetch documentation, download datasets, call other APIs. Restricted to
 * GET/POST/PUT/DELETE to keep the surface area small.
 *
 * Output is the status line + first ~16KB of the body (text). For binary
 * downloads the agent should use shell + curl-equivalent: not available on
 * stock Android, so for binary we tell them to fetch via this tool and
 * save_file via write_file is not appropriate — we leave a clear error.
 */
class HttpFetchTool(
    private val client: OkHttpClient = defaultClient()
) : AgentTool {

    override val name = "http_fetch"
    override val description = "HTTP request (GET/POST/PUT/DELETE)."
    override val parametersSchema = objSchema(
        properties = mapOf(
            "url" to strProp(),
            "method" to strProp(enum = listOf("GET", "POST", "PUT", "DELETE")),
            "headers" to strProp(),
            "body" to strProp(),
            "timeout_ms" to intProp(min = 1000, max = 60_000)
        ),
        required = listOf("url")
    )

    override suspend fun invoke(args: JsonObject): ToolResult = withContext(Dispatchers.IO) {
        val url = args["url"]?.jsonPrimitive?.content
            ?: return@withContext ToolResult(false, "Missing 'url'.")
        val method = (args["method"]?.jsonPrimitive?.content ?: "GET").uppercase()
        val headersRaw = args["headers"]?.jsonPrimitive?.content
        val body = args["body"]?.jsonPrimitive?.content
        val timeoutMs = args["timeout_ms"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1000, 60_000) ?: 30_000

        if (method !in setOf("GET", "POST", "PUT", "DELETE")) {
            return@withContext ToolResult(false, "Unsupported method: $method")
        }

        val reqTimeoutClient = client.newBuilder()
            .callTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .build()

        val reqBuilder = Request.Builder().url(url)
        if (!headersRaw.isNullOrBlank()) {
            runCatching {
                val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                val obj = json.parseToJsonElement(headersRaw).jsonObject
                obj.forEach { (k, v) -> reqBuilder.header(k, v.jsonPrimitive.content) }
            }.onFailure { e ->
                return@withContext ToolResult(false, "Invalid headers JSON: ${e.message}")
            }
        }

        when (method) {
            "GET" -> reqBuilder.get()
            "DELETE" -> reqBuilder.delete()
            else -> {
                val mt = "application/json; charset=utf-8".toMediaTypeOrNull()
                reqBuilder.method(method, (body ?: "").toRequestBody(mt))
            }
        }

        runCatching {
            reqTimeoutClient.newCall(reqBuilder.build()).execute().use { resp ->
                val respBody = resp.body?.string() ?: ""
                val truncated = if (respBody.length > 6_000) {
                    respBody.take(6_000) + "\n…[truncated, ${respBody.length} chars]"
                } else respBody
                val out = "HTTP ${resp.code}\n$truncated"
                ToolResult(resp.isSuccessful, out, meta = mapOf("url" to url, "status" to resp.code.toString()))
            }
        }.getOrElse { e ->
            ToolResult(false, "Request failed: ${e.message}", meta = mapOf("url" to url))
        }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
    }
}
