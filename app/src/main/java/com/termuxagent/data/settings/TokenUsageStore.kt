package com.termuxagent.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val Context.tokenUsageDataStore: DataStore<Preferences> by preferencesDataStore(name = "sasuke_token_usage")

data class TokenUsageStats(
    val todayDateKey: String = "",
    val todayTokens: Int = 0,
    val todayPromptTokens: Int = 0,
    val todayCompletionTokens: Int = 0,
    val allTimeTokens: Long = 0L,
    val dailyLimit: Int = FreeApiConfig.DAILY_FREE_TOKEN_LIMIT
) {
    val remainingTokens: Int
        get() = (dailyLimit - todayTokens).coerceAtLeast(0)

    val remainingFraction: Float
        get() = if (dailyLimit <= 0) 0f else (remainingTokens.toFloat() / dailyLimit.toFloat()).coerceIn(0f, 1f)

    val remainingPercent: Int
        get() = (remainingFraction * 100f).toInt().coerceIn(0, 100)

    val isLimitReached: Boolean
        get() = todayTokens >= dailyLimit
}

object TokenUsageStore {
    private val KEY_DATE = stringPreferencesKey("today_date_key")
    private val KEY_TODAY_TOKENS = intPreferencesKey("today_tokens")
    private val KEY_TODAY_PROMPT = intPreferencesKey("today_prompt_tokens")
    private val KEY_TODAY_COMPLETION = intPreferencesKey("today_completion_tokens")
    private val KEY_ALL_TIME = longPreferencesKey("all_time_tokens")

    fun currentDateKey(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    fun timeUntilMidnightLabel(): String {
        val now = Calendar.getInstance()
        val nextMidnight = (now.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffMs = (nextMidnight.timeInMillis - now.timeInMillis).coerceAtLeast(0L)
        val totalMin = (diffMs / 60_000L).toInt()
        val hours = totalMin / 60
        val mins = totalMin % 60
        return if (hours > 0) "in ${hours}h ${mins}m" else "in ${mins}m"
    }

    fun flow(context: Context): Flow<TokenUsageStats> = context.tokenUsageDataStore.data.map { p ->
        val today = currentDateKey()
        val storedDate = p[KEY_DATE] ?: today
        val isSameDay = storedDate == today
        TokenUsageStats(
            todayDateKey = today,
            todayTokens = if (isSameDay) (p[KEY_TODAY_TOKENS] ?: 0).coerceAtLeast(0) else 0,
            todayPromptTokens = if (isSameDay) (p[KEY_TODAY_PROMPT] ?: 0).coerceAtLeast(0) else 0,
            todayCompletionTokens = if (isSameDay) (p[KEY_TODAY_COMPLETION] ?: 0).coerceAtLeast(0) else 0,
            allTimeTokens = (p[KEY_ALL_TIME] ?: 0L).coerceAtLeast(0L)
        )
    }

    suspend fun ensureDateFresh(context: Context) {
        val today = currentDateKey()
        context.tokenUsageDataStore.edit { p ->
            val storedDate = p[KEY_DATE]
            if (storedDate != today) {
                p[KEY_DATE] = today
                p[KEY_TODAY_TOKENS] = 0
                p[KEY_TODAY_PROMPT] = 0
                p[KEY_TODAY_COMPLETION] = 0
            }
        }
    }

    suspend fun recordUsage(
        context: Context,
        promptTokens: Int,
        completionTokens: Int,
        totalTokens: Int,
        countTowardDailyFree: Boolean
    ) {
        val safeTotal = totalTokens.coerceAtLeast(0)
        val safeIn = promptTokens.coerceAtLeast(0)
        val safeOut = completionTokens.coerceAtLeast(0)
        if (safeTotal == 0 && safeIn == 0 && safeOut == 0) return

        val today = currentDateKey()
        context.tokenUsageDataStore.edit { p ->
            val storedDate = p[KEY_DATE]
            val curToday = if (storedDate == today) (p[KEY_TODAY_TOKENS] ?: 0) else 0
            val curIn = if (storedDate == today) (p[KEY_TODAY_PROMPT] ?: 0) else 0
            val curOut = if (storedDate == today) (p[KEY_TODAY_COMPLETION] ?: 0) else 0
            val curAll = p[KEY_ALL_TIME] ?: 0L

            p[KEY_DATE] = today
            if (countTowardDailyFree) {
                p[KEY_TODAY_TOKENS] = curToday + safeTotal
                p[KEY_TODAY_PROMPT] = curIn + safeIn
                p[KEY_TODAY_COMPLETION] = curOut + safeOut
            } else if (storedDate != today) {
                p[KEY_TODAY_TOKENS] = 0
                p[KEY_TODAY_PROMPT] = 0
                p[KEY_TODAY_COMPLETION] = 0
            }
            p[KEY_ALL_TIME] = curAll + safeTotal.toLong()
        }
    }
}
