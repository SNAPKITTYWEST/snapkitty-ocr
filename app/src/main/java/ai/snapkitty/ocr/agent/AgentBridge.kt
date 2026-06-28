package ai.snapkitty.ocr.agent

import ai.snapkitty.ocr.OcrResult
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Pushes OCR results to the SnapKitty sovereign agent stack.
 *
 * Targets (all optional — graceful degradation if offline):
 *   1. snapkitty-shell  :3700  — shell API, triggers THE_BOOK ingestion workflow
 *   2. ROBOB            :4600  — shadow orchestrator, routes to Brain for analysis
 *   3. ABZU IDE         :4000  — Phoenix LiveView, live feed of incoming pages
 *
 * Each push is WORM-sealed on the receiving end.
 */
class AgentBridge {

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val JSON = "application/json; charset=utf-8".toMediaType()

    // Shell API endpoint — primary target
    private val SHELL_URL = "http://10.0.2.2:3700/ocr/ingest"     // emulator: 10.0.2.2 = localhost
    // For real device on LAN, set your machine's IP:
    // private val SHELL_URL = "http://192.168.1.X:3700/ocr/ingest"

    private val ROBOB_URL = "http://10.0.2.2:4600/ocr/book_page"
    private val ABZU_URL  = "http://10.0.2.2:4000/api/book_page"

    fun pushOcrResult(result: OcrResult) {
        scope.launch {
            val payload = buildPayload(listOf(result))
            postJson(SHELL_URL, payload, "shell")
            postJson(ROBOB_URL, payload, "robob")
            postJson(ABZU_URL,  payload, "abzu")
        }
    }

    fun pushAllResults(results: List<OcrResult>) {
        scope.launch {
            val payload = buildPayload(results)
            postJson(SHELL_URL, payload, "shell")
            postJson(ROBOB_URL, payload, "robob")
            postJson(ABZU_URL,  payload, "abzu")
        }
    }

    private fun buildPayload(results: List<OcrResult>): String {
        val pages = JSONArray()
        for (r in results) {
            pages.put(JSONObject().apply {
                put("tag",        r.tag)
                put("text",       r.text)
                put("word_count", r.wordCount)
                put("confidence", r.confidence)
                put("worm_hash",  r.wormHash)
                put("timestamp",  r.timestamp)
                put("page_index", r.pageIndex)
            })
        }
        return JSONObject().apply {
            put("source",  "snapkitty-ocr")
            put("book",    "THE_BOOK")
            put("pages",   pages)
            put("total",   results.size)
            put("seal",    "⬡ Ω ↺ Ψ Δ Λ Σ Φ α")
        }.toString()
    }

    private fun postJson(url: String, json: String, target: String) {
        try {
            val body = json.toRequestBody(JSON)
            val req  = Request.Builder().url(url).post(body)
                .addHeader("X-Sovereign-Source", "snapkitty-ocr")
                .addHeader("X-Book-Agent", "THE_BOOK_INGESTION")
                .build()

            client.newCall(req).execute().use { response ->
                if (response.isSuccessful) {
                    android.util.Log.d("AgentBridge", "[$target] ✓ pushed ${json.length} bytes")
                } else {
                    android.util.Log.w("AgentBridge", "[$target] HTTP ${response.code}")
                }
            }
        } catch (e: IOException) {
            // Graceful degradation — log only, never crash
            android.util.Log.w("AgentBridge", "[$target] offline: ${e.message}")
        }
    }

    fun cleanup() = scope.cancel()
}
