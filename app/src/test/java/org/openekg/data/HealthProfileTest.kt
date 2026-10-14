package org.openekg.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class HealthProfileTest {
    @Test fun bmiAndCategory() {
        assertEquals(22.86, bmiOf(175.0, 70.0)!!, 0.01)   // 70 / 1.75^2
        assertEquals("normal", bmiCategory(bmiOf(175.0, 70.0)))
        assertEquals("obese", bmiCategory(31.0))
        assertNull(bmiOf(null, 70.0))
    }

    @Test fun snapshotUsesLatestAndComputesBmi() {
        val profile = Profile(name = "A", sex = "Female", medications = listOf("Beta blocker"))
        val m = listOf(
            Measurement(1000, MeasureType.HEIGHT, 165.0),
            Measurement(2000, MeasureType.WEIGHT, 80.0),
            Measurement(3000, MeasureType.WEIGHT, 60.0),           // newer weight wins
            Measurement(2500, MeasureType.SYSTOLIC, 120.0),
            Measurement(2500, MeasureType.DIASTOLIC, 80.0),
        )
        val s = healthSnapshot(profile, m, atMs = 4000)
        assertEquals(60.0, s.weightKg!!, 1e-9)
        assertEquals(22.04, s.bmi!!, 0.01)                         // 60 / 1.65^2
        assertEquals(120, s.systolic); assertEquals(80, s.diastolic)
        assertEquals("Female", s.sex)
        assertEquals(listOf("Beta blocker"), s.medications)
    }

    @Test fun ageFromBirthdate() {
        val cal = Calendar.getInstance().apply { set(1990, Calendar.JUNE, 15) }
        val now = Calendar.getInstance().apply { set(2026, Calendar.OCTOBER, 13) }
        assertEquals(36, ageYears(cal.timeInMillis, now.timeInMillis))
    }
}
