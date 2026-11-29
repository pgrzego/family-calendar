package pl.pandadev.calendar.core.time

/**
 * Hybrid logical clock value attached to every op (doc/sync.md, "Hybrid logical clock").
 *
 * Ordered by wall time, then counter, then device id. [encode] gives a fixed-width string whose
 * plain string order is the same as [compareTo], so the value can be stored and compared as text.
 */
public data class Hlc(
    val wallMillis: Long,
    val counter: Int,
    val deviceId: String,
) : Comparable<Hlc> {
    init {
        require(wallMillis in 0..MAX_WALL_MILLIS) { "wallMillis out of range" }
        require(counter in 0..MAX_COUNTER) { "counter out of range" }
        require(DEVICE_ID.matches(deviceId)) { "invalid device id" }
    }

    override fun compareTo(other: Hlc): Int =
        compareValuesBy(this, other, Hlc::wallMillis, Hlc::counter, Hlc::deviceId)

    /** `<wallMillis, 16 digits>-<counter, 4 digits>-<deviceId>` */
    public fun encode(): String =
        wallMillis.toString().padStart(WALL_DIGITS, '0') + "-" +
            counter.toString().padStart(COUNTER_DIGITS, '0') + "-" + deviceId

    public companion object {
        internal const val MAX_COUNTER: Int = 9_999
        private const val MAX_WALL_MILLIS = 9_999_999_999_999_999L
        private const val WALL_DIGITS = 16
        private const val COUNTER_DIGITS = 4

        /** 128 random bits in RFC 4648 base32, without padding (doc/data-model.md, Device). */
        private val DEVICE_ID = Regex("[A-Z2-7]{26}")
        private val ENCODED = Regex("""(\d{16})-(\d{4})-([A-Z2-7]{26})""")

        /** Parses the output of [encode]; throws [IllegalArgumentException] on anything else. */
        public fun parse(text: String): Hlc {
            val match = requireNotNull(ENCODED.matchEntire(text)) { "invalid HLC" }
            val (wall, counter, deviceId) = match.destructured
            return Hlc(wall.toLong(), counter.toInt(), deviceId)
        }
    }
}
