package com.beamprompter.recording

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioTimingTest {
    @Test fun cameraStartsLate() {
        val timing = AudioTiming(2_000_000, 2_250_000)
        assertEquals(8_000L, timing.skipBytes)
        assertEquals(0L, timing.presentationUs(0))
        assertEquals(2_000_000L, timing.presentationUs(32_000))
    }

    @Test fun microphoneStartsLate() {
        val timing = AudioTiming(2_250_000, 2_000_000)
        assertEquals(0L, timing.skipBytes)
        assertEquals(250_000L, timing.presentationUs(0))
        assertEquals(2_250_000L, timing.presentationUs(32_000))
    }

    @Test fun longTakesUseWholeSamplesAndLongTimestamps() {
        val timing = AudioTiming(7_200_000_000, 7_200_000_100)
        assertEquals(2L, timing.skipBytes)
        assertEquals(7_200_000_000L, timing.presentationUs(115_200_000))
    }
}
