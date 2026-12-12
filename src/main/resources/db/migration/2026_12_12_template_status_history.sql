-- ----------------------------------------------------------------------------
-- Migration for an EXISTING schema (fresh installs get the same result from
-- template.sql). Step T1 of docs/architecture/97-analytics-reporting-schema.sql
-- (doc 98 task 1.2). Run once, before deploying the build that writes template
-- history: under ddl-auto=validate (prod) that build will not start without
-- the table. Dev (ddl-auto=update) would create it on its own.
--
-- What it does
--   * New table template_status_history: one row per change of a template's
--     STATUS, QUALITY or CATEGORY, with Meta's reason when sent. Feeds the
--     template-approval analytics and the template history list.
--
-- Safe on existing data: a new, empty table; nothing else changes.
-- Re-runnable: CREATE TABLE IF NOT EXISTS.
--
-- APPLIED: dev 2026-12-12 (through the 97 script). Live: not yet.
-- ----------------------------------------------------------------------------

-- Run in the database the template service uses (DB_NAME; on the dev server
-- apargo_wa_messaging for every service).

CREATE TABLE IF NOT EXISTS template_status_history (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,

  template_id BIGINT NOT NULL,
  project_id BIGINT NOT NULL,

  change_type VARCHAR(10) NOT NULL,      -- STATUS / QUALITY / CATEGORY
  value_before VARCHAR(30) NULL,
  value_after VARCHAR(30) NULL,
  reason VARCHAR(1000) NULL,

  changed_at DATETIME(6) NOT NULL,

  INDEX idx_template_changed (template_id, changed_at),
  INDEX idx_project_changed (project_id, changed_at)
) ENGINE=InnoDB;
