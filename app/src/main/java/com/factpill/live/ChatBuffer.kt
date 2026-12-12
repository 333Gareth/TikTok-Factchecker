package com.factpill.live

import android.content.Context
import org.json.JSONArray
import java.util.concurrent.CopyOnWriteArrayList

data class CapturedComment(
    val text: String,
    val isLikelyClaim: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)

object ChatBuffer {
    private const val MAX_COMMENTS = 15
    private const val PREFS_NAME = "factpill_prefs"
    private const val KEY_RECEIPTS = "saved_receipts"
    private const val KEY_GEMINI_API = "gemini_api_key"

    private val comments = CopyOnWriteArrayList<CapturedComment>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    private val claimPattern = Regex(
        "(\\d+%|\\b(1[89]\\d{2}|20[0-2]\\d)\\b|\\b(illegal|legal|law|study|studies|proven|fact|percent|million|billion|trillion|nhs|tax|inflation|gdp|crime|stats|statistics|actually|false|fake|banned)\\b)",
        RegexOption.IGNORE_CASE
    )

    private val noisePattern = Regex(
        "^(joined|liked the live|shared the live|followed the host|sent\\s.+|welcome|hi|hello|hey|lol|lmao|haha+|w+|l+)$",
        RegexOption.IGNORE_CASE
    )

    fun addComment(rawText: String) {
        val cleaned = rawText.trim().replace(Regex("\\s+"), " ")
        if (cleaned.length < 8 || cleaned.length > 220) return
        if (noisePattern.matches(cleaned)) return
        if (comments.any { it.text.equals(cleaned, ignoreCase = true) }) return

        val likelyClaim = claimPattern.containsMatchIn(cleaned)
        comments.add(0, CapturedComment(cleaned, likelyClaim))
        while (comments.size > MAX_COMMENTS) {
            comments.removeAt(comments.size - 1)
        }
        listeners.forEach { it.invoke() }
    }

    fun getComments(): List<CapturedComment> = comments.toList()

    fun getClaimCount(): Int = comments.count { it.isLikelyClaim }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun saveApiKey(context: Context, key: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GEMINI_API, key.trim())
            .apply()
    }

    fun getApiKey(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_GEMINI_API, "")?.trim() ?: ""
    }

    fun saveReceipt(context: Context, receipt: String) {
        val list = getSavedReceipts(context).toMutableList()
        if (!list.contains(receipt)) {
            list.add(0, receipt)
            val arr = JSONArray()
            list.take(40).forEach { arr.put(it) }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_RECEIPTS, arr.toString())
                .apply()
        }
    }

    fun getSavedReceipts(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RECEIPTS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun clearReceipts(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECEIPTS, "[]")
            .apply()
    }
}
