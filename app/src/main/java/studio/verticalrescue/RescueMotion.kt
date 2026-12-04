package studio.verticalrescue

/** Shared across the system's home and lock engines. Time advances only on visible frames. */
internal class RescueMotion {
    private var position = 0f
    private var lastFrame = -1L
    private var wasLocked = false
    private var coldUnlock = false

    fun screenOff() {
        position = 0f
        lastFrame = -1L
        wasLocked = false
        coldUnlock = true
    }

    fun userPresent() {
        // If Android skipped the lock wallpaper entirely, start home at the caught pose.
        if (coldUnlock && !wasLocked) position = 1f
        coldUnlock = false
        lastFrame = -1L
    }

    fun frame(now: Long, locked: Boolean): Float {
        if (locked) wasLocked = true
        val elapsed = if (lastFrame < 0) 0L else (now-lastFrame).coerceIn(0L, 64L)
        lastFrame = now
        position = (position + elapsed / 1600f * (if (locked) 1f else -1f)).coerceIn(0f, 1f)
        return position * position * (3f - 2f * position)
    }
}
