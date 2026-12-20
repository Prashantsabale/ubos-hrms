# Architecture & integration contract

```
Android app (Kotlin, XML views)
  ├─ UI: role-scoped fragments, RecyclerView, Material Components
  ├─ Domain (pure JVM): RbacPolicy, ShiftEngine, PayrollEngine, SmartAudit, ConflictResolver, Money
  └─ Data: UbosDbHelper (SQLite), repositories, append-only AuditLogger, SyncEngine (outbox)

Enterprise side (manual deployment)
  HTTPS REST gateway (OAuth2 bearer, scopes, rate limits, request signing)
  └─ PostgreSQL 16: canonical masters, payroll, audit, outbox receipts
```

## Sync contract

`POST {gateway_url}` with `Authorization: Bearer <token>`:

```json
{"records":[{"entity":"punch","entity_id":"12","payload":{"epoch_ms":1766210000000},
             "idempotency_key":"punch-12-1766210000000-MANUAL","revision":1}]}
```

Response:

```json
{"results":[{"entity_id":"12","idempotency_key":"punch-12-...",
             "status":"APPLIED|CONFLICT|REJECTED","revision":2,
             "server":{"entity":"punch","revision":3,"updated_at":1766210100000,
                       "idempotency_key":"gateway-...","payload":{}}}]}
```

Conflict handling: equal idempotency key → SKIP; client revision newer → UPLOAD; server revision newer → strategy `SERVER_WINS` (download), `LOCAL_WINS` (retry upload) or `MANUAL` (review queue). Failed records get exponential backoff up to 5 minutes.

## Why no direct Postgres/Capacitor from the APK

- Android has no supported JDBC driver for PostgreSQL; putting DB credentials in a mobile app is a critical secret leak. The gateway owns the connection, enforces RBAC/RLS and signs requests.
- Capacitor wraps web apps; this deliverable is a native Kotlin app. The offline-first guarantee is provided natively by durable SQLite writes plus idempotent replay, which is the same architectural pattern.

## Non-negotiable preservation rules

No delete/replace/breaking change. Additive migrations only. Finalized payroll is immutable. Never write undocumented Ascent tables; read-only discovery first. No legal rate may be hardcoded as timeless truth; every rule pack carries jurisdiction, effective dates, source, verification date, approver and test cases.
