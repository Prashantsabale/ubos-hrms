-- UBOS enterprise baseline schema (PostgreSQL 16)
-- Additive-only policy. Run inside a transaction after taking a verified backup.
BEGIN;

CREATE TABLE IF NOT EXISTS schema_migrations (
  version TEXT PRIMARY KEY, applied_at TIMESTAMPTZ NOT NULL DEFAULT now(), checksum TEXT
);

-- Enterprise hierarchy: group -> legal entity -> unit -> branch -> department -> cost centre -> position
CREATE TABLE IF NOT EXISTS org_entities (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  kind TEXT NOT NULL CHECK (kind IN ('GROUP','LEGAL_ENTITY','UNIT','BRANCH','DEPARTMENT','COST_CENTRE','POSITION')),
  parent_id UUID REFERENCES org_entities(id),
  code TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL,
  effective_from DATE NOT NULL DEFAULT CURRENT_DATE,
  effective_to DATE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_org_parent ON org_entities(parent_id);

-- Person and employment are separable (rehire history without duplicate identity).
CREATE TABLE IF NOT EXISTS persons (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  legal_name TEXT NOT NULL,
  date_of_birth DATE,
  gender TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS employees (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  person_id UUID NOT NULL REFERENCES persons(id),
  employee_code TEXT NOT NULL UNIQUE,
  legal_entity_id UUID REFERENCES org_entities(id),
  branch_id UUID REFERENCES org_entities(id),
  department_id UUID REFERENCES org_entities(id),
  position_id UUID REFERENCES org_entities(id),
  manager_employee_id UUID REFERENCES employees(id),
  role_name TEXT NOT NULL DEFAULT 'Employee (System)',
  status TEXT NOT NULL DEFAULT 'ACTIVE',
  bank_account_ref TEXT,
  state_code TEXT NOT NULL DEFAULT 'MH',
  effective_from DATE NOT NULL DEFAULT CURRENT_DATE,
  effective_to DATE,
  revision BIGINT NOT NULL DEFAULT 1,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_emp_branch ON employees(branch_id);
CREATE INDEX IF NOT EXISTS ix_emp_dept ON employees(department_id);
CREATE INDEX IF NOT EXISTS ix_emp_manager ON employees(manager_employee_id);

CREATE TABLE IF NOT EXISTS employments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  employee_id UUID NOT NULL REFERENCES employees(id),
  join_date DATE NOT NULL, exit_date DATE,
  employment_type TEXT NOT NULL DEFAULT 'FULL_TIME',
  pay_group TEXT NOT NULL DEFAULT 'DEFAULT',
  effective_from DATE NOT NULL, effective_to DATE
);

CREATE TABLE IF NOT EXISTS compensation (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  employee_id UUID NOT NULL REFERENCES employees(id),
  component TEXT NOT NULL, amount NUMERIC(18,2) NOT NULL, currency CHAR(3) NOT NULL DEFAULT 'INR',
  effective_from DATE NOT NULL, effective_to DATE,
  formula_version TEXT NOT NULL DEFAULT '1.0',
  approved_by TEXT, source_ref TEXT
);
CREATE INDEX IF NOT EXISTS ix_comp_emp_date ON compensation(employee_id, effective_from);

CREATE TABLE IF NOT EXISTS shifts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(), code TEXT NOT NULL UNIQUE,
  start_minute INTEGER NOT NULL, end_minute INTEGER NOT NULL,
  grace_minutes INTEGER NOT NULL DEFAULT 15, full_day_minutes INTEGER NOT NULL DEFAULT 480,
  half_day_minutes INTEGER NOT NULL DEFAULT 240, ot_after_minutes INTEGER NOT NULL DEFAULT 480,
  ot_cap_minutes INTEGER NOT NULL DEFAULT 180, cross_midnight BOOLEAN NOT NULL DEFAULT false,
  weekly_off_dow INTEGER[] NOT NULL DEFAULT '{7}'
);

CREATE TABLE IF NOT EXISTS punches (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  employee_id UUID NOT NULL REFERENCES employees(id),
  epoch_ms BIGINT NOT NULL, shift_date DATE NOT NULL,
  source TEXT NOT NULL DEFAULT 'MANUAL', device_ref TEXT,
  idempotency_key TEXT NOT NULL UNIQUE,
  received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_punch_emp_day ON punches(employee_id, shift_date);

CREATE TABLE IF NOT EXISTS attendance_days (
  employee_id UUID NOT NULL REFERENCES employees(id), day DATE NOT NULL,
  status TEXT NOT NULL, late_minutes INTEGER NOT NULL DEFAULT 0,
  early_minutes INTEGER NOT NULL DEFAULT 0, worked_minutes INTEGER NOT NULL DEFAULT 0,
  ot_minutes INTEGER NOT NULL DEFAULT 0, paid_days NUMERIC(5,2) NOT NULL DEFAULT 0,
  flags TEXT[] NOT NULL DEFAULT '{}', overlay TEXT,
  calculated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (employee_id, day)
);

CREATE TABLE IF NOT EXISTS statutory_rule_packs (
  id TEXT PRIMARY KEY, jurisdiction TEXT NOT NULL, version TEXT NOT NULL,
  effective_from DATE NOT NULL, effective_to DATE,
  rules_json JSONB NOT NULL, verified BOOLEAN NOT NULL DEFAULT false,
  verified_on DATE, approved_by TEXT, source_ref TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO statutory_rule_packs (id, jurisdiction, version, effective_from, rules_json, source_ref)
VALUES ('ILLUSTRATIVE-MH','MH','seed-1','2026-01-01','{}'::jsonb,
        'ILLUSTRATIVE ONLY - not legal advice; verify official sources')
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS payroll_runs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  period CHAR(7) NOT NULL, status TEXT NOT NULL CHECK (status IN ('DRAFT','AUDITED','FINALIZED','REVERSED')),
  maker TEXT NOT NULL, checker TEXT, rule_pack_id TEXT REFERENCES statutory_rule_packs(id),
  headcount INTEGER NOT NULL DEFAULT 0, gross_total NUMERIC(18,2) NOT NULL DEFAULT 0,
  net_total NUMERIC(18,2) NOT NULL DEFAULT 0, bank_advice_total NUMERIC(18,2) NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(), finalized_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS payroll_results (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  run_id UUID NOT NULL REFERENCES payroll_runs(id), employee_id UUID NOT NULL REFERENCES employees(id),
  formula_version TEXT NOT NULL, earnings_json JSONB NOT NULL, deductions_json JSONB NOT NULL,
  gross NUMERIC(18,2) NOT NULL, net NUMERIC(18,2) NOT NULL, employer_cost NUMERIC(18,2) NOT NULL,
  warnings TEXT[] NOT NULL DEFAULT '{}', UNIQUE (run_id, employee_id)
);

CREATE TABLE IF NOT EXISTS smart_audit_findings (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(), run_id UUID NOT NULL REFERENCES payroll_runs(id),
  check_code TEXT NOT NULL, severity TEXT NOT NULL, passed BOOLEAN NOT NULL,
  detail TEXT, owner TEXT, resolved_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS retail_audit_items (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(), template TEXT NOT NULL, seq INTEGER NOT NULL,
  category TEXT NOT NULL, title TEXT NOT NULL, severity TEXT NOT NULL, description TEXT
);

CREATE TABLE IF NOT EXISTS retail_audit_results (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(), store_code TEXT NOT NULL, day DATE NOT NULL,
  item_id UUID NOT NULL REFERENCES retail_audit_items(id), status TEXT NOT NULL,
  note TEXT, auditor TEXT NOT NULL, updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (store_code, day, item_id)
);

CREATE TABLE IF NOT EXISTS master_definitions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(), name TEXT NOT NULL UNIQUE,
  fields_json JSONB NOT NULL, active BOOLEAN NOT NULL DEFAULT true
);
CREATE TABLE IF NOT EXISTS master_records (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(), definition_id UUID NOT NULL REFERENCES master_definitions(id),
  values_json JSONB NOT NULL, revision BIGINT NOT NULL DEFAULT 1,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Append-only audit log; revoke UPDATE/DELETE from application role.
CREATE TABLE IF NOT EXISTS audit_log (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  ts TIMESTAMPTZ NOT NULL DEFAULT now(), actor TEXT NOT NULL, role TEXT NOT NULL,
  action TEXT NOT NULL, entity TEXT NOT NULL, entity_id TEXT NOT NULL,
  detail TEXT, before_hash TEXT, after_hash TEXT,
  correlation_id UUID
);
CREATE INDEX IF NOT EXISTS ix_audit_ts ON audit_log(ts DESC);

CREATE TABLE IF NOT EXISTS sync_outbox_receipts (
  idempotency_key TEXT PRIMARY KEY, entity TEXT NOT NULL, entity_id TEXT NOT NULL,
  applied_at TIMESTAMPTZ NOT NULL DEFAULT now(), server_revision BIGINT NOT NULL DEFAULT 1,
  result TEXT NOT NULL
);

COMMIT;
