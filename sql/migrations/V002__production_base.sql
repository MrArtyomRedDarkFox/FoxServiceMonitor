-- FoxServiceMonitor: additive migration for PostgreSQL 16.
-- Apply on a restored copy first. No changes to existing columns or rows.
BEGIN;
SELECT pg_advisory_xact_lock(11002002);
CREATE TABLE IF NOT EXISTS public.schema_migrations (
    version integer PRIMARY KEY,
    description text NOT NULL,
    applied_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS public.audit_log (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    db_actor text NOT NULL DEFAULT session_user,
    table_name text NOT NULL,
    operation text NOT NULL CHECK (operation IN ('INSERT','UPDATE','DELETE')),
    entity_id bigint NOT NULL,
    old_data jsonb,
    new_data jsonb
);
CREATE INDEX IF NOT EXISTS idx_audit_entity_time ON public.audit_log(entity_id, occurred_at DESC);
CREATE TABLE IF NOT EXISTS public.backup_log (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    started_at timestamptz NOT NULL,
    finished_at timestamptz NOT NULL,
    status text NOT NULL CHECK (status IN ('SUCCESS','FAILED')),
    file_name text NOT NULL,
    size_bytes bigint NOT NULL CHECK (size_bytes >= 0),
    details text,
    CHECK (finished_at >= started_at)
);
CREATE OR REPLACE VIEW public.v_app_current_status AS
SELECT a.id AS app_id, a.name, a.health_url,
       COALESCE(h.status, 'UNKNOWN') AS status,
       h.reason, h.http_status, h.response_ms, h.checked_at
FROM public.apps a
LEFT JOIN LATERAL (
    SELECT status, reason, http_status, response_ms, checked_at
    FROM public.health_checks
    WHERE app_id = a.id
    ORDER BY checked_at DESC, id DESC LIMIT 1
) h ON true;
-- Deliberately omit health_url and credentials from audit snapshots.
CREATE OR REPLACE FUNCTION public.audit_apps_change() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE before_data jsonb; after_data jsonb; app_key bigint;
BEGIN
    IF TG_OP <> 'INSERT' THEN
        before_data := jsonb_build_object('name', OLD.name, 'created_by', OLD.created_by);
        app_key := OLD.id;
    END IF;
    IF TG_OP <> 'DELETE' THEN
        after_data := jsonb_build_object('name', NEW.name, 'created_by', NEW.created_by);
        app_key := NEW.id;
    END IF;
    INSERT INTO public.audit_log(table_name, operation, entity_id, old_data, new_data)
    VALUES (TG_TABLE_NAME, TG_OP, app_key, before_data, after_data);
    IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END;
$$;
DROP TRIGGER IF EXISTS trg_audit_apps ON public.apps;
CREATE TRIGGER trg_audit_apps AFTER INSERT OR UPDATE OR DELETE ON public.apps
FOR EACH ROW EXECUTE FUNCTION public.audit_apps_change();
INSERT INTO public.schema_migrations(version, description)
VALUES (2, 'Production base: audit, backup log, current status view')
ON CONFLICT (version) DO NOTHING;
COMMIT;
