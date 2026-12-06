package com.infoprime.karoointervals.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WorkoutStepsTest {

    private fun doc(json: String) = Json.parseToJsonElement(json) as JsonObject

    /** Shape of the Intervals workout_doc for the "Race plan - lap by lap" workout (first steps). */
    private val racePlan = doc(
        """{"steps":[
            {"text":"Press lap L1 NEUTRAL","duration":150,"power":{"start":45,"end":55,"units":"%ftp"}},
            {"text":"Press lap L2","duration":125},
            {"text":"Press lap L8 PULL AT FRONT","duration":115},
            {"text":"Press lap COOL DOWN","duration":150}
        ]}""",
    )

    @Test
    fun `labels come out in order and lose the Press lap prefix`() {
        val labels = WorkoutSteps.labels(racePlan)
        assertEquals(4, labels.size)
        assertEquals("L1 NEUTRAL", WorkoutSteps.cleanLabel(labels[0]))
        assertEquals("L8 PULL AT FRONT", WorkoutSteps.cleanLabel(labels[2]))
        assertEquals("COOL DOWN", WorkoutSteps.cleanLabel(labels[3]))
    }

    @Test
    fun `cleaning keeps other text and handles case and blanks`() {
        assertEquals("L2", WorkoutSteps.cleanLabel("press LAP L2"))
        assertEquals("Warm up", WorkoutSteps.cleanLabel("Warm up"))
        assertEquals("Lapping the field", WorkoutSteps.cleanLabel("Lapping the field"))
        assertNull(WorkoutSteps.cleanLabel("Press lap"))
        assertNull(WorkoutSteps.cleanLabel(""))
        assertNull(WorkoutSteps.cleanLabel(null))
    }

    @Test
    fun `repeat blocks are expanded`() {
        val labels = WorkoutSteps.labels(
            doc(
                """{"steps":[
                    {"text":"Warm up","duration":600},
                    {"reps":3,"text":"3x","steps":[{"text":"Tempo","duration":600},{"duration":300}]},
                    {"text":"Cool down","duration":300}
                ]}""",
            ),
        )
        assertEquals(listOf("Warm up", "Tempo", "", "Tempo", "", "Tempo", "", "Cool down"), labels)
    }

    @Test
    fun `missing or odd workout docs give no labels`() {
        assertEquals(emptyList(), WorkoutSteps.labels(null))
        assertEquals(emptyList(), WorkoutSteps.labels(doc("""{"description":"x"}""")))
    }

    @Test
    fun `step numbering is one-based until Karoo reports a zero`() {
        var w = KarooWorkout().withStep(8, 17)
        assertEquals(7, w.stepIndex) // Karoo's "8/17" is the 8th step
        w = KarooWorkout().withStep(0, 17)
        assertEquals(true, w.zeroBased)
        w = w.withStep(7, 17)
        assertEquals(7, w.stepIndex)
    }

    @Test
    fun `field text uses the label, a step number, or nothing`() {
        val planned = PlannedWorkout(1, "2026-12-09", "Race plan", 34 * 60, 42.0, 86.0, WorkoutSteps.labels(racePlan))
        assertEquals("L8 PULL AT FRONT", StepLabel.forField(KarooWorkout().withStep(3, 4), planned))
        assertEquals("Step 3", StepLabel.forField(KarooWorkout().withStep(3, 4), planned.copy(stepLabels = emptyList())))
        assertNull(StepLabel.forField(null, planned))
    }

    @Test
    fun `next step shows the following label, then Last step`() {
        val planned = PlannedWorkout(1, "2026-12-09", "Race plan", 34 * 60, 42.0, 86.0, WorkoutSteps.labels(racePlan))
        assertEquals("L8 PULL AT FRONT", StepLabel.nextForField(KarooWorkout().withStep(2, 4), planned))
        assertEquals("COOL DOWN", StepLabel.nextForField(KarooWorkout().withStep(3, 4), planned))
        assertEquals("Last step", StepLabel.nextForField(KarooWorkout().withStep(4, 4), planned))
        // No Intervals plan matched: numbered from Karoo's step count.
        assertEquals("Step 3", StepLabel.nextForField(KarooWorkout().withStep(2, 4), null))
        assertEquals("Last step", StepLabel.nextForField(KarooWorkout().withStep(4, 4), null))
        assertNull(StepLabel.nextForField(null, planned))
    }

    @Test
    fun `step count picks the race plan over similar-length rides on the same day`() {
        val raceDay = Baseline(
            fetchedAtEpochMs = 0, today = "2026-12-09", weekStart = "2026-12-07",
            ctlYesterday = 45.0, atlYesterday = 50.0, cilYesterday = 42.0,
            weekActivities = emptyList(),
            weekPlanned = listOf(
                PlannedWorkout(1, "2026-12-09", "Bike-train-bike to race", 35 * 60, 17.0, 54.0, listOf("")),
                PlannedWorkout(2, "2026-12-09", "Race plan", 34 * 60, 42.0, 86.0, List(17) { "Press lap L$it" }),
                PlannedWorkout(3, "2026-12-09", "Ride home", 50 * 60, 30.0, 60.0, listOf("")),
            ),
        )
        assertEquals(2L, WorkoutMatch.plannedFor(raceDay, 35 * 60.0, karooStepCount = 17)?.id)
        // Without a step count, duration decides (and would pick the 35 min ride).
        assertEquals(1L, WorkoutMatch.plannedFor(raceDay, 35 * 60.0)?.id)
    }
}
