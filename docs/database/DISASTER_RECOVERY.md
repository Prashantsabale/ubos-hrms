# Disaster recovery runbook

## Backups

```sh
# Daily encrypted logical backup
pg_dump -Fc -Z3 -h <host> -U ubos -d ubos -f /secure/backups/ubos_$(date +%F).dump
sha256sum /secure/backups/ubos_$(date +%F).dump >> /secure/backups/SHA256SUMS
```

Retention: 35 daily, 12 monthly, 1 baseline taken before any migration. Copy to a second storage account/region.

## Restore drill (weekly, in a scratch instance)

```sh
createdb ubos_restore_test
pg_restore -h <host> -U ubos -d ubos_restore_test /secure/backups/ubos_latest.dump
psql -h <host> -U ubos -d ubos_restore_test -c "SELECT count(*) FROM employees;"
psql -h <host> -U ubos -d ubos_restore_test -c "SELECT period,status,net_total FROM payroll_runs ORDER BY created_at DESC LIMIT 5;"
```

Pass criteria: counts match the production snapshot record, payroll totals reconcile, indexes present (`\d+`), and the app's sync adapter can read the scratch gateway.

## Incident procedure

1. Freeze writes at the gateway; notify Prashant Sabale and the payroll owner.
2. Preserve the failing environment (logs, WAL segments, device outbox queues).
3. Restore the last verified dump into a clean instance; do not overwrite in place until verified.
4. Replay `sync_outbox_receipts` in idempotency order; skipped keys are already applied.
5. Reconcile headcount, gross, deductions, net and bank advice for affected periods.
6. Run Smart Audit on every affected payroll run; obtain owner sign-off for exceptions.
7. Resume writes and record the incident, RPO/RTO achieved and corrective actions in `audit_log`.

## Device loss

`ubos.db` is app-private. After reinstall, open Tools → Offline sync and replay the queue only after the server receipts confirm which idempotency keys were applied. Never clear app data on a device with unsynced punches.
