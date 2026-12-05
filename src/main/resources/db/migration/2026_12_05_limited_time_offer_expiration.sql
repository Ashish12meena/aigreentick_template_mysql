-- ----------------------------------------------------------------------------
-- Migration for an EXISTING schema (fresh installs get the same result from
-- template.sql). Run once, before deploying the build that stores a limited
-- time offer's has_expiration: under ddl-auto=validate (prod) that build will
-- not start without the column. Dev (ddl-auto=update) adds it on its own.
--
-- What it does
--   * whatsapp_template_components gains has_expiration, the
--     limited_time_offer.has_expiration flag of a LIMITED_TIME_OFFER component.
--     The offer text itself stays in the existing `text` column.
--
-- Safe on existing data: a nullable column is added, nothing else changes.
-- Re-running fails with "Duplicate column name", which is harmless.
-- ----------------------------------------------------------------------------

-- Run in the database the template service uses (DB_NAME; on the dev server
-- apargo_wa_messaging for every service).

ALTER TABLE whatsapp_template_components
  ADD COLUMN has_expiration TINYINT(1) NULL AFTER code_expiration_minutes;
