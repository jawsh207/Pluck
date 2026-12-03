package app.music.pluck.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FormattingTest {
    @Test fun durations() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("0:42", formatDuration(42))
        assertEquals("4:13", formatDuration(253))
        assertEquals("59:59", formatDuration(3599))
        assertEquals("1:00:00", formatDuration(3600))
        assertEquals("1:02:03", formatDuration(3723))
        assertEquals("", formatDuration(-1))
    }

    @Test fun millis() {
        assertEquals("0:00", formatMillis(999))
        assertEquals("3:07", formatMillis(187_400))
        assertEquals("", formatMillis(-1))
    }
}
