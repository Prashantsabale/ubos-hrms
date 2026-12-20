-- Additive migration 002: row-level security and measured query indexes.
-- Review and take a verified backup before applying. Rollback below (commented).
BEGIN;

ALTER TABLE employees ENABLE ROW LEVEL SECURITY;
ALTER TABLE punches ENABLE ROW LEVEL SECURITY;
ALTER TABLE attendance_days ENABLE ROW LEVEL SECURITY;

-- Gateway sets app.current_branch and app.current_employee per request.
CREATE POLICY emp_branch_scope ON employees
  USING (branch_id::text = coalesce(current_setting('app.current_branch', true), branch_id::text)
         OR current_setting('app.current_role', true) IN ('Super Admin','Auditor (System)'));
CREATE POLICY punch_branch_scope ON punches
  USING (employee_id IN (SELECT id FROM employees));
CREATE POLICY day_branch_scope ON attendance_days
  USING (employee_id IN (SELECT id FROM employees));

CREATE INDEX IF NOT EXISTS ix_punch_epoch ON punches(epoch_ms);
CREATE INDEX IF NOT EXISTS ix_outbox_receipt_time ON sync_outbox_receipts(applied_at DESC);
CREATE INDEX IF NOT EXISTS ix_payroll_run_period ON payroll_runs(period, status);

-- ROLLBACK (manual, owner-approved only):
-- DROP POLICY IF EXISTS day_branch_scope ON attendance_days;
-- DROP POLICY IF EXISTS punch_branch_scope ON punches;
-- DROP POLICY IF EXISTS emp_branch_scope ON employees;
COMMIT;
