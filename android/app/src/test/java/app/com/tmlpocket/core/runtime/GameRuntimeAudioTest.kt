package app.com.tmlpocket.core.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

class GameRuntimeAudioTest {
    @Test
    fun resolvesAudioDriverByPreferenceAndSdk() {
        assertEquals("aaudio", GameRuntime.resolveAudioDriver("auto", 35))
        assertEquals("aaudio", GameRuntime.resolveAudioDriver(null, 27))
        assertEquals("openslES", GameRuntime.resolveAudioDriver("auto", 26))
        assertEquals("openslES", GameRuntime.resolveAudioDriver("aaudio", 26))
        assertEquals("aaudio", GameRuntime.resolveAudioDriver("aaudio", 35))
        assertEquals("openslES", GameRuntime.resolveAudioDriver("openslES", 35))
        assertEquals("aaudio", GameRuntime.resolveAudioDriver("unknown", 35))
    }
}
