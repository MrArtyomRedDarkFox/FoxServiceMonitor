-- FoxServiceMonitor / PostgreSQL 16. Apply after V002, first on test database.
BEGIN;
SELECT pg_advisory_xact_lock(11002002);
DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM public.schema_migrations WHERE version=2) THEN
    RAISE EXCEPTION 'V002 is required';
  END IF;
  IF EXISTS (SELECT 1 FROM public.schema_migrations WHERE version=3) THEN
    RAISE EXCEPTION 'V003 already applied';
  END IF;
END $$;
-- Prevent changes while the status cache is initialized.
LOCK TABLE public.apps, public.health_checks IN SHARE ROW EXCLUSIVE MODE;
ALTER TABLE public.apps ADD COLUMN current_status varchar(7) NOT NULL DEFAULT 'UNKNOWN',
  ADD COLUMN current_checked_at timestamptz,
  ADD COLUMN current_check_id bigint,
  ADD CONSTRAINT apps_current_status_check CHECK (current_status IN ('UNKNOWN','UP','DOWN')),
  ADD CONSTRAINT apps_current_observation_check CHECK (
    (current_status='UNKNOWN' AND current_checked_at IS NULL AND current_check_id IS NULL)
    OR (current_status IN ('UP','DOWN') AND current_checked_at IS NOT NULL AND current_check_id IS NOT NULL));
-- Preserve audit for application metadata; exclude cache-only updates.
DROP TRIGGER trg_audit_apps ON public.apps;
CREATE TRIGGER trg_audit_apps AFTER INSERT OR DELETE OR UPDATE OF id,name,health_url,created_at,created_by ON public.apps
FOR EACH ROW EXECUTE FUNCTION public.audit_apps_change();
-- Source of truth remains health_checks. Serialize refresh per app under READ COMMITTED.
CREATE FUNCTION public.refresh_app_status(p_app_id bigint) RETURNS void
LANGUAGE plpgsql SET search_path = pg_catalog, public AS $$
DECLARE v_status varchar(7); v_at timestamptz; v_id bigint;
BEGIN
  PERFORM 1 FROM public.apps WHERE id=p_app_id FOR NO KEY UPDATE;
  IF NOT FOUND THEN RETURN; END IF; -- parent being deleted (cascade)
  SELECT h.status,h.checked_at,h.id INTO v_status,v_at,v_id
  FROM public.health_checks h WHERE h.app_id=p_app_id
  ORDER BY h.checked_at DESC,h.id DESC LIMIT 1;
  UPDATE public.apps SET current_status=COALESCE(v_status,'UNKNOWN'),
      current_checked_at=v_at,current_check_id=v_id
  WHERE id=p_app_id AND (current_status,current_checked_at,current_check_id)
    IS DISTINCT FROM (COALESCE(v_status,'UNKNOWN'),v_at,v_id);
END $$;
CREATE FUNCTION public.sync_app_status() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, public AS $$
BEGIN
  IF TG_OP='DELETE' THEN
    PERFORM public.refresh_app_status(OLD.app_id);
  ELSIF TG_OP='INSERT' THEN
    PERFORM public.refresh_app_status(NEW.app_id);
  ELSIF OLD.app_id=NEW.app_id THEN
    PERFORM public.refresh_app_status(NEW.app_id);
  ELSE
    PERFORM public.refresh_app_status(LEAST(OLD.app_id,NEW.app_id));
    PERFORM public.refresh_app_status(GREATEST(OLD.app_id,NEW.app_id));
  END IF;
  RETURN NULL;
END $$;
CREATE TRIGGER trg_sync_app_status AFTER INSERT OR UPDATE OR DELETE ON public.health_checks
FOR EACH ROW EXECUTE FUNCTION public.sync_app_status();
DO $$ DECLARE a record; BEGIN
  FOR a IN SELECT id FROM public.apps ORDER BY id LOOP
    PERFORM public.refresh_app_status(a.id);
  END LOOP;
END $$;
-- Time-weighted availability, consistent with the Java prototype's observation model.
-- [from,to), last observation carries forward; before first observation is unknown.
CREATE FUNCTION public.calculate_uptime(p_app_id bigint,p_from timestamptz,p_to timestamptz)
RETURNS TABLE(uptime_percent numeric, covered_seconds numeric, downtime_seconds numeric, complete_coverage boolean)
LANGUAGE plpgsql STABLE SET search_path = pg_catalog, public AS $$
DECLARE total_seconds numeric;
BEGIN
  IF p_from IS NULL OR p_to IS NULL OR NOT isfinite(p_from) OR NOT isfinite(p_to)
     OR p_from>=p_to OR p_to>now() OR p_to-p_from>interval '31 days' THEN
    RAISE EXCEPTION 'Invalid interval: from < to <= now, maximum 31 days' USING ERRCODE='22023';
  END IF;
  IF NOT EXISTS(SELECT 1 FROM public.apps a WHERE a.id=p_app_id) THEN
    RAISE EXCEPTION 'Application not found: %',p_app_id USING ERRCODE='22023';
  END IF;
  total_seconds := extract(epoch FROM p_to-p_from);
  RETURN QUERY
  WITH prior AS (
    SELECT p_from AS t,h.id,h.status FROM public.health_checks h
    WHERE h.app_id=p_app_id AND h.checked_at<=p_from
    ORDER BY h.checked_at DESC,h.id DESC LIMIT 1
  ), points AS (
    SELECT * FROM prior UNION ALL
    SELECT h.checked_at,h.id,h.status FROM public.health_checks h
    WHERE h.app_id=p_app_id AND h.checked_at>p_from AND h.checked_at<p_to
  ), segments AS (
    SELECT status,extract(epoch FROM lead(t,1,p_to) OVER(ORDER BY t,id)-t) AS seconds FROM points
  ), totals AS (
    SELECT coalesce(sum(seconds),0) AS covered,
           coalesce(sum(seconds) FILTER(WHERE status='DOWN'),0) AS down FROM segments
  ) SELECT CASE WHEN covered>0 THEN round(100*(covered-down)/covered,2) END,
      covered,down,covered=total_seconds FROM totals;
END $$;
-- No implicit EXECUTE for every database user.
REVOKE EXECUTE ON FUNCTION public.refresh_app_status(bigint),public.sync_app_status(),public.calculate_uptime(bigint,timestamptz,timestamptz) FROM PUBLIC;
DO $$ BEGIN
  IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='fox_access') THEN
    GRANT EXECUTE ON FUNCTION public.calculate_uptime(bigint,timestamptz,timestamptz) TO fox_access;
  END IF;
END $$;
INSERT INTO public.schema_migrations(version,description) VALUES(3,'Time-weighted availability and status synchronization');
COMMIT;
