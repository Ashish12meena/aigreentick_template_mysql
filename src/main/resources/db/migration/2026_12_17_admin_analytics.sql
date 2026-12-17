-- ----------------------------------------------------------------------------
-- Migration for an EXISTING schema (fresh installs get the same result from
-- template.sql). PART 4 of docs/architecture/107-system-analytics-schema.sql
-- (doc 107, phase P4).
--
-- What it does
--   * Index idx_type_changed (change_type, changed_at, template_id) on
--     template_status_history. The other indexes start with template_id or
--     project_id; the system view (GET /api/v1/admin/analytics/template-approvals)
--     asks for "change_type = 'STATUS' and changed_at in the period" across
--     all projects. template_id lets the join to whatsapp_templates read the
--     index only.
--
-- Safe on existing data: adding an index copies no rows (INPLACE); the table
-- is small. Re-runnable: the index is added only when missing. Any time: the
-- build reads correctly without it, only slower.
--
-- APPLIED: dev 2026-12-17 (through the 107 script). Live: not yet.
-- ----------------------------------------------------------------------------

-- Run in the database the template service uses (DB_NAME; on the dev server
-- apargo_wa_messaging for every service).

DROP PROCEDURE IF EXISTS template_admin_analytics_add_index;

DELIMITER $$
CREATE PROCEDURE template_admin_analytics_add_index()
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'template_status_history'
                  AND INDEX_NAME = 'idx_type_changed') THEN
        SELECT 'OK template_status_history.idx_type_changed: already there' AS step;
    ELSE
        ALTER TABLE template_status_history
            ADD INDEX idx_type_changed (change_type, changed_at, template_id);
        SELECT 'ADDED template_status_history.idx_type_changed' AS step;
    END IF;
END$$
DELIMITER ;

CALL template_admin_analytics_add_index();

DROP PROCEDURE IF EXISTS template_admin_analytics_add_index;

-- Rollback:
--   ALTER TABLE template_status_history DROP INDEX idx_type_changed;
