package com.keiichi.medguidelines

import com.keiichi.medguidelines.data.ChildPughLabExtraction
import com.keiichi.medguidelines.data.ChildPughLabGrades
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChildPughLabExtractionTest {

    private fun grade(tbil: Double?, alb: Double?, inr: Double?, ptp: Double? = null) =
        ChildPughLabExtraction.grade(
            listOfNotNull(
                tbil?.let { "TBIL" to it }, alb?.let { "ALB" to it },
                inr?.let { "INR" to it }, ptp?.let { "PTP" to it },
            ).toMap()
        )

    @Test
    fun gradesAtBoundaries() {
        assertEquals(ChildPughLabGrades(0, 0, 0), grade(1.9, 3.6, 1.69))
        assertEquals(ChildPughLabGrades(1, 1, 1), grade(2.0, 3.5, 1.7))
        assertEquals(ChildPughLabGrades(1, 1, 1), grade(3.0, 2.8, 2.3))
        assertEquals(ChildPughLabGrades(2, 2, 2), grade(3.1, 2.7, 2.31))
    }

    @Test
    fun fallsBackToPtPercentWhenInrMissing() {
        assertEquals(0, grade(null, null, null, 80.0).pt)
        assertEquals(1, grade(null, null, null, 40.0).pt)
        assertEquals(2, grade(null, null, null, 39.0).pt)
        assertNull(grade(null, null, null, null).pt)
    }
}
