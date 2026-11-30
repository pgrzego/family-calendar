package pl.pandadev.calendar.data.local

/** A sealed bundle waiting for upload, with its `seq`. */
internal class PreparedBundle(val seq: Long, val bytes: ByteArray)
