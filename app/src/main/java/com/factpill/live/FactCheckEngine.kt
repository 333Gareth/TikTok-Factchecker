package com.factpill.live

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class FactCheckResult(
    val verdict: String,
    val receipt: String,
    val isProMode: Boolean
)

object FactCheckEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun verifyClaim(
        context: Context,
        claim: String,
        fallacyMode: Boolean = false
    ): FactCheckResult = withContext(Dispatchers.IO) {
        val apiKey = ChatBuffer.getApiKey(context)
        if (apiKey.isNotEmpty()) {
            val aiResult = queryGemini(apiKey, claim, fallacyMode)
            if (aiResult != null) return@withContext aiResult
        }

        if (fallacyMode) {
            return@withContext detectLocalFallacy(claim)
        }

        val ddg = queryDuckDuckGo(claim)
        if (ddg != null) return@withContext ddg

        val wiki = queryWikipedia(claim)
        if (wiki != null) return@withContext wiki

        FactCheckResult(
            verdict = "NO INSTANT MATCH",
            receipt = "No quick wiki match for \"${claim.take(45)}\". Add a free Gemini key in settings for live web checks.",
            isProMode = false
        )
    }

    private fun queryGemini(apiKey: String, claim: String, fallacyMode: Boolean): FactCheckResult? {
        return try {
            val prompt = if (fallacyMode) {
                "Analyze this live debate quote for logical fallacies: \"$claim\". " +
                    "Reply in plain text with line 1 as the FALLACY NAME (or NONE), and line 2 as a punchy TikTok comment under 135 characters explaining why."
            } else {
                "Fact-check this live debate claim using current facts: \"$claim\". " +
                    "Reply in plain text with line 1 as ONLY one of: TRUE, FALSE, MISLEADING, UNVERIFIED. " +
                    "Line 2 must be a punchy, neutral TikTok comment receipt under 135 characters including the key stat or source."
            }

            val payload = JSONObject().apply {
                put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                ))
                if (!fallacyMode) {
                    put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
                }
            }

            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$apiKey"
            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val json = JSONObject(body)
                val text = json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim() ?: return null

                val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
                val verdict = lines.firstOrNull()?.uppercase()?.take(24) ?: "CHECKED"
                val receipt = lines.drop(1).joinToString(" ").ifEmpty { text }.take(140)
                FactCheckResult(verdict, receipt, true)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun queryDuckDuckGo(query: String): FactCheckResult? {
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "FactPillLive/1.0")
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string() ?: return null)
                val abstract = json.optString("AbstractText").trim()
                val source = json.optString("AbstractSource").trim()
                if (abstract.isNotEmpty()) {
                    val suffix = if (source.isNotEmpty()) " ($source)" else ""
                    val maxLen = (136 - suffix.length).coerceAtLeast(40)
                    val clipped = abstract.take(maxLen).trimEnd('.', ' ') + "." + suffix
                    FactCheckResult("INSTANT FACT", clipped.take(140), false)
                } else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun queryWikipedia(query: String): FactCheckResult? {
        return try {
            val cleanedQuery = query
                .replace(Regex("\\b(is it true|fact check|actually|they said|he said|she said)\\b", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifEmpty { query }

            val encoded = URLEncoder.encode(cleanedQuery, "UTF-8")
            val searchUrl = "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=1&format=json"
            val searchReq = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "FactPillLive/1.0 (Android)")
                .build()

            val title = client.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string() ?: return null)
                json.optJSONObject("query")
                    ?.optJSONArray("search")
                    ?.optJSONObject(0)
                    ?.optString("title")
            } ?: return null

            val encodedTitle = URLEncoder.encode(title.replace(" ", "_"), "UTF-8")
            val summaryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/$encodedTitle"
            val summaryReq = Request.Builder()
                .url(summaryUrl)
                .header("User-Agent", "FactPillLive/1.0 (Android)")
                .build()

            client.newCall(summaryReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string() ?: return null)
                val extract = json.optString("extract").trim()
                if (extract.isNotEmpty()) {
                    val firstSentence = extract.substringBefore(". ")
                    val receipt = "Fact ($title): ${firstSentence.take(115)} (Wiki)".take(140)
                    FactCheckResult("WIKI SUMMARY", receipt, false)
                } else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun detectLocalFallacy(claim: String): FactCheckResult {
        val lower = claim.lowercase()
        return when {
            lower.contains("what about") || lower.contains("yeah but") ->
                FactCheckResult("WHATABOUTISM", "Fallacy: Whataboutism — deflecting the point by bringing up a separate issue instead of answering.", false)
            lower.contains("everyone knows") || lower.contains("everybody knows") || lower.contains("most people") ->
                FactCheckResult("BANDWAGON", "Fallacy: Appeal to Popularity — claiming something is true just because 'everyone knows' it.", false)
            lower.contains("you're just") || lower.contains("you are an idiot") || lower.contains("stupid") ->
                FactCheckResult("AD HOMINEM", "Fallacy: Ad Hominem — attacking the person instead of addressing their actual argument.", false)
            lower.contains("always") || lower.contains("never") || lower.contains("every single") ->
                FactCheckResult("HASTY GENERALIZATION", "Fallacy: Hasty Generalization — using absolutes ('always/never') without proving every case.", false)
            else ->
                FactCheckResult("TIP: PRO AI", "No basic keyword fallacy matched. Add a Gemini API key in settings for full AI fallacy analysis.", false)
        }
    }
}
