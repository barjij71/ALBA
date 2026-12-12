package com.alba.assistant.voice

/** Central microphone ownership: one consumer at a time. */
object MicrophoneOwnership {
    enum class Owner { BACKGROUND_WAKE, FOREGROUND_VOICE, PUSH_TO_TALK, RELEASED }
    @Volatile var owner: Owner = Owner.RELEASED
        private set
    fun acquire(next: Owner): Boolean {
        if (owner == Owner.RELEASED || owner == next ||
            next == Owner.FOREGROUND_VOICE || next == Owner.PUSH_TO_TALK
        ) { owner = next; return true }
        return false
    }
    fun release(current: Owner) {
        if (owner == current) owner = Owner.RELEASED
    }
}
