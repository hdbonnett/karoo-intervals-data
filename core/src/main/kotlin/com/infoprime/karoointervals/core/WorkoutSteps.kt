package com.infoprime.karoointervals.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

object WorkoutSteps {

    /**
     * One text entry per step, in the order a device plays them: repeat blocks ("3x") are
     * expanded, so the list lines up with the Karoo's step number. Steps without text give "".
     *
     * [workoutDoc] is an Intervals event's `workout_doc`: { "steps": [ { "text": ..., ... },
     * { "reps": 3, "steps": [ ... ] }, ... ] }.
     */
    fun labels(workoutDoc: JsonObject?): List<String> =
        (workoutDoc?.get("steps") as? JsonArray)?.let(::flatten).orEmpty()

    private fun flatten(steps: JsonArray): List<String> = steps.flatMap { element ->
        val step = element as? JsonObject ?: return@flatMap emptyList()
        val nested = step["steps"] as? JsonArray
        if (nested != null) {
            val reps = step.int("reps")?.coerceIn(1, 100) ?: 1
            val inner = flatten(nested)
            List(reps) { inner }.flatten()
        } else {
            listOf(step.string("text").orEmpty())
        }
    }

    /** "Press lap L8 PULL AT FRONT" -> "L8 PULL AT FRONT". Blank -> null. */
    fun cleanLabel(text: String?): String? = text
        ?.replace(PRESS_LAP, "")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    private val PRESS_LAP = Regex("""^\s*press\s+lap\b[\s:\-–]*""", RegexOption.IGNORE_CASE)

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonElement)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonElement)?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
}

/**
 * The workout running on the Karoo, as far as Karoo reports it.
 *
 * @property lengthSecs longest "time remaining" seen, i.e. the workout's length at its start (0 if unknown)
 * @property currentStep Karoo's current step number, as reported
 * @property stepCount Karoo's number of steps in the workout
 * @property zeroBased whether Karoo counts steps from 0; null until seen
 */
data class KarooWorkout(
    val lengthSecs: Double = 0.0,
    val currentStep: Int? = null,
    val stepCount: Int? = null,
    val zeroBased: Boolean? = null,
) {
    /** Current step as a 0-based index. Karoo's own display is 1-based, so that's assumed until a 0 is seen. */
    val stepIndex: Int?
        get() = currentStep?.let { if (zeroBased == true) it else it - 1 }?.takeIf { it >= 0 }

    /** Records a new step reading and learns whether Karoo counts from 0 or 1. */
    fun withStep(step: Int?, count: Int?): KarooWorkout {
        val base = when {
            step == 0 -> true
            step != null && count != null && step == count && zeroBased != true -> false
            else -> zeroBased
        }
        return copy(currentStep = step ?: currentStep, stepCount = count ?: stepCount, zeroBased = base)
    }
}

object StepLabel {
    /**
     * Text for the "Workout step" field: the step's label from Intervals without "Press lap",
     * "Step n" for a step without a label, or null when no workout is running.
     */
    fun forField(workout: KarooWorkout?, planned: PlannedWorkout?): String? {
        workout ?: return null
        val index = workout.stepIndex ?: return null
        val labels = planned?.stepLabels.orEmpty()
        return WorkoutSteps.cleanLabel(labels.getOrNull(index)) ?: "Step ${index + 1}"
    }

    /**
     * Text for the "Next workout step" field: the following step's label, "Step n" if it has none,
     * "Last step" when the current step is the last, or null when no workout is running.
     */
    fun nextForField(workout: KarooWorkout?, planned: PlannedWorkout?): String? {
        workout ?: return null
        val next = (workout.stepIndex ?: return null) + 1
        val count = planned?.stepLabels?.size?.takeIf { it > 0 } ?: workout.stepCount
        if (count != null && next >= count) return "Last step"
        val labels = planned?.stepLabels.orEmpty()
        return WorkoutSteps.cleanLabel(labels.getOrNull(next)) ?: "Step ${next + 1}"
    }
}
