package com.ubos.hr.domain

enum class SyncStrategy { SERVER_WINS, LOCAL_WINS, MANUAL }

enum class SyncAction { UPLOAD, DOWNLOAD, REVIEW, SKIP }

data class VersionedRecord(
    val entity: String,
    val entityId: String,
    val revision: Long,
    val updatedAt: Long,
    val idempotencyKey: String,
    val payload: String = "",
)

data class Resolution(val action: SyncAction, val reason: String, val winner: VersionedRecord?)

/** Deterministic offline-first conflict resolution with idempotency tie-break. */
object ConflictResolver {
    fun resolve(local: VersionedRecord, server: VersionedRecord?, strategy: SyncStrategy): Resolution {
        if (server == null) return Resolution(SyncAction.UPLOAD, "No server record; first sync", local)
        if (local.idempotencyKey == server.idempotencyKey) {
            return Resolution(SyncAction.SKIP, "Idempotency key already applied", server)
        }
        if (local.revision > server.revision) {
            return Resolution(SyncAction.UPLOAD, "Local revision newer", local)
        }
        if (server.revision > local.revision) {
            return when (strategy) {
                SyncStrategy.SERVER_WINS -> Resolution(SyncAction.DOWNLOAD, "Server revision newer", server)
                SyncStrategy.LOCAL_WINS -> Resolution(SyncAction.UPLOAD, "Local-wins policy override", local)
                SyncStrategy.MANUAL -> Resolution(SyncAction.REVIEW, "Concurrent change requires review", server)
            }
        }
        val winner = if (local.updatedAt != server.updatedAt) {
            if (local.updatedAt > server.updatedAt) local else server
        } else if (local.idempotencyKey <= server.idempotencyKey) local else server
        val action = if (winner === local) SyncAction.UPLOAD else SyncAction.DOWNLOAD
        return Resolution(action, "Equal revision; deterministic tie-break applied", winner)
    }
}
