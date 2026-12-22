package com.ubos.hr.data

import com.ubos.hr.domain.ConflictResolver
import com.ubos.hr.domain.SyncStrategy
import com.ubos.hr.domain.VersionedRecord
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Offline-first outbox. Punches and master changes are written to local SQLite first.
 * This engine replays them to an enterprise REST/Postgres gateway with idempotency keys,
 * retry/backoff and deterministic conflict resolution. A mobile client must never connect
 * directly to PostgreSQL; the gateway holds the database credentials.
 */
class SyncEngine(private val db: UbosDbHelper, private val prefs: AppPrefs) {

    fun enqueue(entity: String, entityId: String, payload: String, idempotencyKey: String, revision: Long) {
        db.writableDatabase.insertWithOnConflict("outbox", null, android.content.ContentValues().apply {
            put("entity", entity); put("entity_id", entityId); put("operation", "UPSERT")
            put("payload", payload); put("idempotency_key", idempotencyKey)
            put("revision", revision); put("status", "PENDING")
            put("attempts", 0); put("created_at", System.currentTimeMillis())
        }, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE)
    }

    /** Gateway credentials and sync strategy may only be changed by a sync administrator. */
    fun configure(gatewayUrl: String, token: String, strategy: SyncStrategy) {
        if (!prefs.sessionActive) throw SecurityException("Authentication required")
        if (!com.ubos.hr.domain.RbacPolicy.can(prefs.roleName, com.ubos.hr.domain.Permission.MANAGE_SYNC)) {
            throw SecurityException("Role '${prefs.roleName}' cannot change sync configuration")
        }
        prefs.gatewayUrl = gatewayUrl.trim()
        prefs.token = token.trim()
        prefs.strategy = strategy
    }

    fun pending(): Int = count("PENDING")

    fun conflicts(): Int = count("CONFLICT")

    private fun count(status: String): Int {
        var n = 0
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM outbox WHERE status=?", arrayOf(status)).use {
            if (it.moveToFirst()) n = it.getInt(0)
        }
        return n
    }

    fun lastResult(): String = db.setting("sync_last_result", "Never synced")

    /** Call only from a background thread. Returns a human-readable summary. */
    @Synchronized
    fun syncOnce(): String {
        if (!prefs.sessionActive) throw SecurityException("Authentication required")
        if (!com.ubos.hr.domain.RbacPolicy.can(prefs.roleName, com.ubos.hr.domain.Permission.MANAGE_SYNC)) {
            throw SecurityException("Role '${prefs.roleName}' cannot trigger synchronization")
        }
        if (prefs.gatewayUrl.isBlank()) {
            return "Gateway URL not configured - ${pending()} records queued locally"
        }
        val rows = mutableListOf<Triple<Long, String, String>>()
        db.readableDatabase.rawQuery(
            "SELECT _id, entity_id, idempotency_key FROM outbox WHERE status IN ('PENDING','FAILED') AND next_retry_at<=? ORDER BY _id LIMIT 50",
            arrayOf(System.currentTimeMillis().toString())).use { c ->
            while (c.moveToNext()) rows.add(Triple(c.getLong(0), c.getString(1), c.getString(2)))
        }
        if (rows.isEmpty()) return "Nothing to sync - queue empty"

        val records = JSONArray()
        rows.forEach { (_, entityId, key) ->
            var payload = ""; var entity = ""; var revision = 1L
            db.readableDatabase.rawQuery("SELECT * FROM outbox WHERE entity_id=? AND idempotency_key=?",
                arrayOf(entityId, key)).use { c ->
                if (c.moveToFirst()) {
                    entity = c.getString(c.getColumnIndexOrThrow("entity"))
                    payload = c.getString(c.getColumnIndexOrThrow("payload"))
                    revision = c.getLong(c.getColumnIndexOrThrow("revision"))
                }
            }
            records.put(JSONObject().put("entity", entity).put("entity_id", entityId)
                .put("payload", JSONObject(payload)).put("idempotency_key", key)
                .put("revision", revision))
        }
        val body = JSONObject().put("records", records).toString()
        val conn = URL(prefs.gatewayUrl).openConnection() as HttpURLConnection
        var summary: String
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            if (prefs.token.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer ${prefs.token}")
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (conn.inputStream ?: conn.errorStream).use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
            }
            if (code !in 200..299) throw IllegalStateException("Gateway HTTP $code: ${text.take(200)}")
            val response = JSONObject(text)
            val results = response.optJSONArray("results") ?: JSONArray()
            var applied = 0; var conflicts = 0; var rejected = 0
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                val entityId = r.optString("entity_id", "")
                val key = r.optString("idempotency_key", "")
                val status = r.optString("status", "REJECTED")
                val rowId = rows.firstOrNull { it.second == entityId && it.third == key }?.first ?: continue
                when (status) {
                    "APPLIED" -> { mark(rowId, "SYNCED", ""); applied++ }
                    "CONFLICT" -> {
                        val server = r.optJSONObject("server")
                        val local = localRecord(rowId)
                        val remote = server?.let {
                            VersionedRecord(it.optString("entity", ""), entityId,
                                it.optLong("revision", 0), it.optLong("updated_at", 0),
                                it.optString("idempotency_key", ""), it.toString())
                        }
                        val resolution = ConflictResolver.resolve(local, remote, prefs.strategy)
                        when (resolution.action) {
                            com.ubos.hr.domain.SyncAction.DOWNLOAD -> mark(rowId, "SYNCED", "server revision applied")
                            com.ubos.hr.domain.SyncAction.UPLOAD -> scheduleRetry(rowId, "client revision retained")
                            else -> mark(rowId, "CONFLICT", resolution.reason)
                        }
                        conflicts++
                    }
                    else -> { mark(rowId, "FAILED", status); rejected++ }
                }
            }
            summary = "Applied $applied, conflicts $conflicts, rejected $rejected"
        } catch (e: Exception) {
            rows.forEach { scheduleRetry(it.first, e.message ?: e::class.simpleName ?: "error") }
            summary = "Sync failed (${e.message?.take(120)}); queued ${rows.size} for retry"
        } finally {
            conn.disconnect()
        }
        db.saveSetting("sync_last_result", summary)
        db.saveSetting("sync_last_at", System.currentTimeMillis().toString())
        return summary
    }

    private fun localRecord(rowId: Long): VersionedRecord {
        var rec = VersionedRecord("", "", 0, 0, "")
        db.readableDatabase.rawQuery("SELECT * FROM outbox WHERE _id=?", arrayOf(rowId.toString())).use { c ->
            if (c.moveToFirst()) rec = VersionedRecord(
                c.getString(c.getColumnIndexOrThrow("entity")),
                c.getString(c.getColumnIndexOrThrow("entity_id")),
                c.getLong(c.getColumnIndexOrThrow("revision")),
                c.getLong(c.getColumnIndexOrThrow("created_at")),
                c.getString(c.getColumnIndexOrThrow("idempotency_key")),
                c.getString(c.getColumnIndexOrThrow("payload")))
        }
        return rec
    }

    private fun mark(rowId: Long, status: String, error: String) {
        db.writableDatabase.update("outbox", android.content.ContentValues().apply {
            put("status", status); put("last_error", error); put("attempts", 0)
        }, "_id=?", arrayOf(rowId.toString()))
    }

    private fun scheduleRetry(rowId: Long, error: String) {
        var attempts = 0
        db.readableDatabase.rawQuery("SELECT attempts FROM outbox WHERE _id=?", arrayOf(rowId.toString())).use {
            if (it.moveToFirst()) attempts = it.getInt(0) + 1
        }
        val delay = minOf(300_000L, 1000L * (1L shl minOf(attempts, 8)))
        db.writableDatabase.update("outbox", android.content.ContentValues().apply {
            put("status", "FAILED"); put("attempts", attempts)
            put("next_retry_at", System.currentTimeMillis() + delay)
            put("last_error", error.take(300))
        }, "_id=?", arrayOf(rowId.toString()))
    }

    fun queue(): List<String> {
        if (!prefs.sessionActive) throw SecurityException("Authentication required")
        if (!com.ubos.hr.domain.RbacPolicy.can(prefs.roleName, com.ubos.hr.domain.Permission.VIEW_INTEGRATIONS)) {
            throw SecurityException("Role '${prefs.roleName}' cannot view the sync queue")
        }
        val out = mutableListOf<String>()
        db.readableDatabase.rawQuery(
            "SELECT entity, entity_id, status, attempts, last_error FROM outbox ORDER BY _id DESC LIMIT 100", null).use { c ->
            while (c.moveToNext()) out.add("${c.getString(0)}:${c.getString(1)} | ${c.getString(2)} " +
                "(tries=${c.getInt(3)}) ${c.getString(4)}")
        }
        return out
    }
}
