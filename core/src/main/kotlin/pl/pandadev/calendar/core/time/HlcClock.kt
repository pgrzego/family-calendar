package pl.pandadev.calendar.core.time

import java.time.Clock

/**
 * Issues [Hlc] values for one device. The wall clock is injected (doc/coding-rules.md,
 * Architecture rules), so tests can move time forwards and backwards.
 */
public class HlcClock(
    private val deviceId: String,
    private val clock: Clock,
    private var last: Hlc? = null,
) {
    /** The greatest timestamp issued or received so far; stored so the clock survives restarts. */
    public val latest: Hlc?
        @Synchronized get() = last

    /** A new timestamp, always greater than every timestamp issued or received before. */
    @Synchronized
    public fun now(): Hlc {
        val physical = clock.millis()
        val previous = last
        val next = when {
            previous == null || physical > previous.wallMillis -> Hlc(physical, 0, deviceId)
            previous.counter < Hlc.MAX_COUNTER -> Hlc(previous.wallMillis, previous.counter + 1, deviceId)
            else -> Hlc(previous.wallMillis + 1, 0, deviceId)
        }
        last = next
        return next
    }

    /** Records a timestamp seen in another device's op, so later local ops sort after it. */
    @Synchronized
    public fun receive(remote: Hlc) {
        val previous = last
        if (previous == null || remote > previous) last = remote
    }
}
