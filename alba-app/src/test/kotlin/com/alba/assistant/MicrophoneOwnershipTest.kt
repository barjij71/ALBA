package com.alba.assistant

import com.alba.assistant.voice.MicrophoneOwnership
import com.alba.assistant.voice.MicrophoneOwnership.Owner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicrophoneOwnershipTest {

    @Test
    fun `foreground voice preempts background wake and release restores it`() {
        MicrophoneOwnership.release(MicrophoneOwnership.owner)
        assertTrue(MicrophoneOwnership.acquire(Owner.BACKGROUND_WAKE))
        // Wake cannot re-acquire over foreground once it takes over.
        assertTrue(MicrophoneOwnership.acquire(Owner.FOREGROUND_VOICE))
        assertEquals(Owner.FOREGROUND_VOICE, MicrophoneOwnership.owner)
        assertFalse(MicrophoneOwnership.acquire(Owner.BACKGROUND_WAKE))
        // A stale wake release must not steal the mic back.
        MicrophoneOwnership.release(Owner.BACKGROUND_WAKE)
        assertEquals(Owner.FOREGROUND_VOICE, MicrophoneOwnership.owner)
        MicrophoneOwnership.release(Owner.FOREGROUND_VOICE)
        assertTrue(MicrophoneOwnership.acquire(Owner.BACKGROUND_WAKE))
        MicrophoneOwnership.release(Owner.BACKGROUND_WAKE)
    }
}
