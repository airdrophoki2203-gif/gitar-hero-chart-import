package com.example

import android.content.Context
import org.json.JSONObject

data class ScoreRecord(
    val highScore: Int = 0,
    val bestAccuracy: Float = 0f,
    val bestCombo: Int = 0,
    val bestRank: String = "-",
    val perfectCount: Int = 0,
    val greatCount: Int = 0,
    val goodCount: Int = 0,
    val missCount: Int = 0,
    val playCount: Int = 0,
)

data class SessionResult(
    val trackId: String,
    val trackTitle: String,
    val difficulty: Difficulty,
    val score: Int,
    val accuracy: Float,
    val maxCombo: Int,
    val perfectCount: Int,
    val greatCount: Int,
    val goodCount: Int,
    val missCount: Int,
    val rank: String,
    val isNewHighScore: Boolean,
    val previousHighScore: Int,
)

/**
 * Penyimpanan High Score offline per lagu dan per tingkat kesulitan.
 */
class ScoreManager(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(trackId: String, difficulty: Difficulty): String =
        "${trackId}__${difficulty.name}"

    fun getRecord(trackId: String, difficulty: Difficulty): ScoreRecord {
        val raw = prefs.getString(key(trackId, difficulty), null) ?: return ScoreRecord()
        return try {
            val obj = JSONObject(raw)
            ScoreRecord(
                highScore = obj.optInt("highScore", 0),
                bestAccuracy = obj.optDouble("bestAccuracy", 0.0).toFloat(),
                bestCombo = obj.optInt("bestCombo", 0),
                bestRank = obj.optString("bestRank", "-"),
                perfectCount = obj.optInt("perfectCount", 0),
                greatCount = obj.optInt("greatCount", 0),
                goodCount = obj.optInt("goodCount", 0),
                missCount = obj.optInt("missCount", 0),
                playCount = obj.optInt("playCount", 0),
            )
        } catch (_: Exception) {
            ScoreRecord()
        }
    }

    fun recordSession(
        trackId: String,
        trackTitle: String,
        difficulty: Difficulty,
        score: Int,
        accuracy: Float,
        maxCombo: Int,
        perfectCount: Int,
        greatCount: Int,
        goodCount: Int,
        missCount: Int,
    ): SessionResult {
        val prev = getRecord(trackId, difficulty)
        val rank = computeRank(accuracy)
        val isNewBest = score > prev.highScore

        val updated = ScoreRecord(
            highScore = maxOf(prev.highScore, score),
            bestAccuracy = maxOf(prev.bestAccuracy, accuracy),
            bestCombo = maxOf(prev.bestCombo, maxCombo),
            bestRank = if (isNewBest || prev.bestRank == "-") rank else prev.bestRank,
            perfectCount = if (isNewBest) perfectCount else prev.perfectCount,
            greatCount = if (isNewBest) greatCount else prev.greatCount,
            goodCount = if (isNewBest) goodCount else prev.goodCount,
            missCount = if (isNewBest) missCount else prev.missCount,
            playCount = prev.playCount + 1,
        )

        val json = JSONObject().apply {
            put("highScore", updated.highScore)
            put("bestAccuracy", updated.bestAccuracy.toDouble())
            put("bestCombo", updated.bestCombo)
            put("bestRank", updated.bestRank)
            put("perfectCount", updated.perfectCount)
            put("greatCount", updated.greatCount)
            put("goodCount", updated.goodCount)
            put("missCount", updated.missCount)
            put("playCount", updated.playCount)
        }
        prefs.edit().putString(key(trackId, difficulty), json.toString()).apply()

        return SessionResult(
            trackId = trackId,
            trackTitle = trackTitle,
            difficulty = difficulty,
            score = score,
            accuracy = accuracy,
            maxCombo = maxCombo,
            perfectCount = perfectCount,
            greatCount = greatCount,
            goodCount = goodCount,
            missCount = missCount,
            rank = rank,
            isNewHighScore = isNewBest && score > 0,
            previousHighScore = prev.highScore,
        )
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "beat_mp3_scores"

        fun computeRank(accuracy: Float): String = when {
            accuracy >= 96f -> "S+"
            accuracy >= 90f -> "S"
            accuracy >= 80f -> "A"
            accuracy >= 70f -> "B"
            accuracy >= 55f -> "C"
            else -> "D"
        }
    }
}
