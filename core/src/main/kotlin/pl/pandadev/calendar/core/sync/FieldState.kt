package pl.pandadev.calendar.core.sync

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import pl.pandadev.calendar.core.time.Hlc

/**
 * The merged state of one synced entity: the JSON value of every field or field group, and the
 * HLC of the op that last set it (doc/sync.md, Per-field last-writer-wins).
 *
 * Keys the app doesn't know (written by a newer version) are kept, so they survive in
 * snapshots. Applying the same ops in any order, any number of times, gives the same state.
 */
public data class FieldState(
    val fields: JsonObject,
    val versions: Map<String, Hlc>,
) {
    /** True when no op has been applied yet: the entity doesn't exist on this phone. */
    public val isEmpty: Boolean get() = versions.isEmpty()

    public val deleted: Boolean get() = (fields[DELETED] as? JsonPrimitive)?.booleanOrNull == true

    /** Each field of [op] replaces the stored one only if [op] is newer than that field's version. */
    public fun apply(op: Op): FieldState {
        val accepted = op.set.filter { (key, _) ->
            val version = versions[key]
            key != ID && (version == null || op.hlc > version)
        }
        if (accepted.isEmpty()) return this
        return FieldState(
            fields = JsonObject(fields + accepted),
            versions = versions + accepted.keys.associateWith { op.hlc },
        )
    }

    /**
     * The `set` of a local edit that turns this state into [updated] (all fields of the edited
     * entity). Only changed keys are included. `deleted`, `createdAt` and `createdBy` are never
     * changed by an edit.
     */
    public fun changesTo(updated: JsonObject): JsonObject =
        JsonObject(updated.filter { (key, value) -> key !in NOT_EDITABLE && fields[key] != value })

    public companion object {
        public const val ID: String = "id"
        public const val DELETED: String = "deleted"
        public const val CREATED_AT: String = "createdAt"
        public const val CREATED_BY: String = "createdBy"
        private val NOT_EDITABLE = setOf(ID, DELETED, CREATED_AT, CREATED_BY)

        public val EMPTY: FieldState = FieldState(JsonObject(emptyMap()), emptyMap())

        /**
         * The `set` of the op that creates an entity: all its fields, stamped with [createdAt]
         * and [createdBy]. `deleted` is left out, so only a delete op ever sets it.
         */
        public fun creationSet(fields: JsonObject, createdAt: Instant, createdBy: String): JsonObject =
            JsonObject(
                fields - ID - DELETED +
                    mapOf(CREATED_AT to JsonPrimitive(createdAt.toString()), CREATED_BY to JsonPrimitive(createdBy)),
            )

        /** The `set` of a delete op. */
        public val DELETE_SET: JsonObject = JsonObject(mapOf(DELETED to JsonPrimitive(true)))
    }
}
