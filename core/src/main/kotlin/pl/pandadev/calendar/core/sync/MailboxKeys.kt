package pl.pandadev.calendar.core.sync

/** One device's bundle, as named in the mailbox. */
public data class BundleKey(val deviceId: String, val seq: Long)

/**
 * Object names in the bucket (doc/sync.md, Files) and the identities bound into each file's
 * encryption (doc/security.md, File encryption). Numbers are zero-padded so a prefix listing
 * returns a device's bundles in order.
 */
public object MailboxKeys {
    public const val FAMILY: String = "family.bin"
    public const val STATE_PREFIX: String = "s_"
    private const val SEQ_DIGITS = 10
    private val BUNDLE = Regex("""b_([A-Z2-7]{26})_(\d{10})\.bin""")
    private val STATE = Regex("""s_([A-Z2-7]{26})\.bin""")

    public fun bundle(deviceId: String, seq: Long): String =
        "${bundlePrefix(deviceId)}${seq.toString().padStart(SEQ_DIGITS, '0')}.bin"

    public fun bundlePrefix(deviceId: String): String = "b_${deviceId}_"

    public fun state(deviceId: String): String = "$STATE_PREFIX$deviceId.bin"

    public fun parseBundle(key: String): BundleKey? =
        BUNDLE.matchEntire(key)?.let { BundleKey(it.groupValues[1], it.groupValues[2].toLong()) }

    public fun parseState(key: String): String? = STATE.matchEntire(key)?.groupValues?.get(1)

    public fun familyIdentity(familyId: String): String = "family/$familyId"

    public fun bundleIdentity(familyId: String, deviceId: String, seq: Long): String = "b/$familyId/$deviceId/$seq"

    public fun stateIdentity(familyId: String, deviceId: String): String = "s/$familyId/$deviceId"
}
