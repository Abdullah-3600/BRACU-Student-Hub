package com.bracu.studenthub.feature

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/** Letter grade to grade points. Edit this one list if your university uses a different scale. */
object GradeScale {
    val points: LinkedHashMap<String, Double> = linkedMapOf(
        "A" to 4.0, "A-" to 3.7, "B+" to 3.3, "B" to 3.0, "B-" to 2.7,
        "C+" to 2.3, "C" to 2.0, "D+" to 1.7, "D" to 1.0, "F" to 0.0,
    )
    val letters: List<String> get() = points.keys.toList()
    fun of(letter: String): Double = points[letter] ?: 0.0
}

@Serializable
data class CgpaCourse(val name: String, val credits: Double, val grade: String)

@Serializable
data class CgpaState(
    val priorCgpa: Double = 0.0,
    val priorCredits: Double = 0.0,
    val courses: List<CgpaCourse> = emptyList(),
)

object CgpaStore {
    private fun prefs(context: Context) = context.getSharedPreferences("cgpa_prefs", Context.MODE_PRIVATE)

    fun load(context: Context): CgpaState = try {
        val text = prefs(context).getString("state", null)
        if (text == null) CgpaState() else Net.json.decodeFromString<CgpaState>(text)
    } catch (e: Exception) {
        CgpaState()
    }

    fun save(context: Context, state: CgpaState) {
        prefs(context).edit().putString("state", Net.json.encodeToString(state)).apply()
    }
}

object CgpaMath {
    fun semesterCredits(courses: List<CgpaCourse>) = courses.sumOf { it.credits }

    fun semesterPoints(courses: List<CgpaCourse>) = courses.sumOf { it.credits * GradeScale.of(it.grade) }

    fun semesterGpa(courses: List<CgpaCourse>): Double? {
        val credits = semesterCredits(courses)
        return if (credits <= 0.0) null else semesterPoints(courses) / credits
    }

    fun cgpa(state: CgpaState): Double? {
        val credits = state.priorCredits + semesterCredits(state.courses)
        if (credits <= 0.0) return null
        return (state.priorCgpa * state.priorCredits + semesterPoints(state.courses)) / credits
    }

    fun totalCredits(state: CgpaState) = state.priorCredits + semesterCredits(state.courses)

    /** GPA needed over [nextCredits] credits to reach [target] CGPA. Above 4.0 means it is out of reach. */
    fun requiredGpa(state: CgpaState, target: Double, nextCredits: Double): Double? {
        if (nextCredits <= 0.0) return null
        val total = totalCredits(state) + nextCredits
        val have = state.priorCgpa * state.priorCredits + semesterPoints(state.courses)
        return (target * total - have) / nextCredits
    }

    fun fmt(v: Double?): String = if (v == null) "-" else "%.2f".format(v)
}
