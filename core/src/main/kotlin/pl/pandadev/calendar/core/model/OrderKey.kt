package pl.pandadev.calendar.core.model

/**
 * Order keys for lists and their items (doc/data-model.md, Ordering): strings of `0–9`, `A–Z`,
 * `a–z`, compared as plain text, read as base-62 fractions between 0 and 1. A key never ends in
 * `0`, so there is always room for another key before or between. Equal keys (two phones
 * inserting at the same spot) are ordered by id.
 */
public object OrderKey {
    private const val DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    private const val MIDDLE = 'V'

    /** Generous: appending a thousand items one by one gives keys of about 30 characters. */
    public const val MAX_LENGTH: Int = 200

    private val KEY = Regex("[0-9A-Za-z]*[1-9A-Za-z]")

    public fun isValid(key: String): Boolean = key.length <= MAX_LENGTH && KEY.matches(key)

    /**
     * A key that sorts after [before] and before [after]. A null [before] means the start of the
     * list, a null [after] its end. Appending or prepending steps the last digit, so keys grow
     * by one character only every few dozen entries.
     */
    public fun between(before: String?, after: String?): String {
        require(before == null || isValid(before)) { "invalid key" }
        require(after == null || isValid(after)) { "invalid key" }
        require(before == null || after == null || before < after) { "keys out of order" }
        return when {
            before == null && after == null -> MIDDLE.toString()
            after == null -> next(requireNotNull(before))
            before == null -> previous(after)
            else -> midpoint(before, after)
        }
    }

    private fun next(key: String): String {
        val last = DIGITS.indexOf(key.last())
        return if (last < DIGITS.lastIndex) key.dropLast(1) + DIGITS[last + 1] else key + MIDDLE
    }

    private fun previous(key: String): String {
        val last = DIGITS.indexOf(key.last())
        // A key can't end in '0': below '1' we go one digit deeper, "1" becoming "0V".
        return if (last > 1) key.dropLast(1) + DIGITS[last - 1] else key.dropLast(1) + DIGITS[0] + MIDDLE
    }

    /** Midpoint of two fractions, [a] < [b]; an empty [a] is 0, a null [b] is 1. */
    private fun midpoint(a: String, b: String?): String {
        if (b != null) {
            // Common prefix, reading missing digits of a as '0'.
            var n = 0
            while (n < b.length && a.getOrElse(n) { DIGITS[0] } == b[n]) n++
            if (n > 0) return b.substring(0, n) + midpoint(a.drop(n), b.drop(n))
        }
        val digitA = if (a.isEmpty()) 0 else DIGITS.indexOf(a[0])
        val digitB = if (b == null) DIGITS.length else DIGITS.indexOf(b[0])
        return when {
            digitB - digitA > 1 -> DIGITS[(digitA + digitB + 1) / 2].toString()
            b != null && b.length > 1 -> b.substring(0, 1)
            else -> DIGITS[digitA] + midpoint(a.drop(1), null)
        }
    }
}
