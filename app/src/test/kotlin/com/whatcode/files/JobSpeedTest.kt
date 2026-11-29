package com.whatcode.files

import org.junit.Assert.assertEquals
import org.junit.Test

class JobSpeedTest {

    @Test
    fun aDurationReadsInTheUnitThatFits() {
        assertEquals("0.0 s", JobSpeed.duration(0))
        assertEquals("0.4 s", JobSpeed.duration(400))
        assertEquals("2.5 s", JobSpeed.duration(2_500))
        assertEquals("9.9 s", JobSpeed.duration(9_949))
        assertEquals("10 s", JobSpeed.duration(10_000))
        assertEquals("18 s", JobSpeed.duration(18_700))
        assertEquals("59 s", JobSpeed.duration(59_999))
        assertEquals("1 min 00 s", JobSpeed.duration(60_000))
        assertEquals("1 min 05 s", JobSpeed.duration(65_400))
        assertEquals("59 min 59 s", JobSpeed.duration(3_599_000))
        assertEquals("1 h 00 min", JobSpeed.duration(3_600_000))
        assertEquals("2 h 07 min", JobSpeed.duration(7_650_000))
    }

    @Test
    fun aNegativeDurationReadsAsZero() {
        assertEquals("0.0 s", JobSpeed.duration(-5))
    }

    @Test
    fun theSuffixGivesTheTimeAndTheRate() {
        assertEquals(" in 18 s · 111 files/s", JobSpeed.suffix(2000, 18_000))
        assertEquals(" in 2.5 s · 800 files/s", JobSpeed.suffix(2000, 2_500))
        assertEquals(" in 1 min 05 s · 31 files/s", JobSpeed.suffix(2000, 65_000))
    }

    @Test
    fun aSlowRateKeepsOneDecimal() {
        assertEquals(" in 4.0 s · 2.5 files/s", JobSpeed.suffix(10, 4_000))
        assertEquals(" in 10 s · 0.5 files/s", JobSpeed.suffix(5, 10_000))
    }

    @Test
    fun theRateIsLeftOutWhenItWouldMeanLittle() {
        // One file, a run under a second, and a rate that would read 0.0.
        assertEquals(" in 5.0 s", JobSpeed.suffix(1, 5_000))
        assertEquals(" in 0.4 s", JobSpeed.suffix(300, 400))
        assertEquals(" in 2 h 00 min", JobSpeed.suffix(3, 7_200_000))
        assertEquals(" in 3.0 s", JobSpeed.suffix(0, 3_000))
    }

    @Test
    fun nothingIsAddedWhenTheTimeIsNotKnown() {
        assertEquals("", JobSpeed.suffix(2000, 0))
        assertEquals("", JobSpeed.suffix(2000, -1))
    }
}
