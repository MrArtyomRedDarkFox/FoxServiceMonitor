-- Test only in foxmonitor_pp_test. Fixture changes are rolled back.
BEGIN;
DO $$
DECLARE u text := 'pp_v3_'||txid_current(); a bigint; b bigint; last_id bigint;
  t timestamptz := '2020-01-01 00:00:00+00'; r record; s text; n bigint;
BEGIN
  INSERT INTO public.users(username,password_hash,role) VALUES(u,'not-a-login-hash','USER');
  INSERT INTO public.apps(name,health_url,created_by) VALUES(u,'http://demo:8081/actuator/health',u) RETURNING id INTO a;
  SELECT current_status INTO s FROM public.apps WHERE id=a;
  IF s IS DISTINCT FROM 'UNKNOWN' THEN RAISE EXCEPTION 'Expected UNKNOWN'; END IF;
  SELECT * INTO r FROM public.calculate_uptime(a,t,t+interval '10 minutes');
  IF r.uptime_percent IS NOT NULL OR r.covered_seconds<>0 OR r.complete_coverage THEN RAISE EXCEPTION 'No observation failed'; END IF;
  INSERT INTO public.health_checks(app_id,status,reason,http_status,response_ms,checked_at) VALUES
    (a,'UP','OK',200,10,t),(a,'DOWN','SERVICE_DOWN',503,20,t+interval '5 minutes');
  SELECT * INTO r FROM public.calculate_uptime(a,t,t+interval '10 minutes');
  IF r.uptime_percent IS DISTINCT FROM 50.00 OR r.covered_seconds<>600 OR r.downtime_seconds<>300 OR NOT r.complete_coverage THEN RAISE EXCEPTION 'Full coverage failed: %',r; END IF;
  SELECT * INTO r FROM public.calculate_uptime(a,t-interval '5 minutes',t+interval '10 minutes');
  IF r.uptime_percent IS DISTINCT FROM 50.00 OR r.covered_seconds<>600 OR r.complete_coverage THEN RAISE EXCEPTION 'Partial coverage failed: %',r; END IF;
  SELECT current_status INTO s FROM public.apps WHERE id=a;
  IF s IS DISTINCT FROM 'DOWN' THEN RAISE EXCEPTION 'Expected DOWN'; END IF;
  -- An older check must not overwrite the latest status.
  INSERT INTO public.health_checks(app_id,status,reason,response_ms,checked_at) VALUES(a,'UP','OK',1,t-interval '1 second');
  SELECT current_status INTO s FROM public.apps WHERE id=a;
  IF s IS DISTINCT FROM 'DOWN' THEN RAISE EXCEPTION 'Out-of-order check failed'; END IF;
  -- Same timestamp: larger ID wins; removing it restores previous status.
  INSERT INTO public.health_checks(app_id,status,reason,response_ms,checked_at) VALUES(a,'UP','OK',1,t+interval '5 minutes') RETURNING id INTO last_id;
  SELECT current_status INTO s FROM public.apps WHERE id=a;
  IF s IS DISTINCT FROM 'UP' THEN RAISE EXCEPTION 'Tie-break failed'; END IF;
  DELETE FROM public.health_checks WHERE id=last_id;
  SELECT current_status INTO s FROM public.apps WHERE id=a;
  IF s IS DISTINCT FROM 'DOWN' THEN RAISE EXCEPTION 'Delete refresh failed'; END IF;
  UPDATE public.health_checks SET status='UP',reason='OK',http_status=200 WHERE app_id=a AND checked_at=t+interval '5 minutes';
  SELECT current_status INTO s FROM public.apps WHERE id=a;
  IF s IS DISTINCT FROM 'UP' THEN RAISE EXCEPTION 'Update refresh failed'; END IF;
  BEGIN
    PERFORM public.calculate_uptime(a,t,t);
    RAISE EXCEPTION 'Invalid interval accepted';
  EXCEPTION WHEN invalid_parameter_value THEN NULL;
  END;
  BEGIN
    DELETE FROM public.users WHERE username=u;
    RAISE EXCEPTION 'Parent deletion accepted';
  EXCEPTION WHEN foreign_key_violation THEN NULL;
  END;
  BEGIN
    INSERT INTO public.health_checks(app_id,status,reason,response_ms,checked_at) VALUES(-1,'UP','OK',1,t);
    RAISE EXCEPTION 'Orphan accepted';
  EXCEPTION WHEN foreign_key_violation THEN NULL;
  END;
  SELECT count(*) INTO n FROM public.audit_log WHERE entity_id=a AND table_name='apps';
  IF n<>1 THEN RAISE EXCEPTION 'Cache polluted audit: %',n; END IF;
  DELETE FROM public.apps WHERE id=a;
  IF EXISTS(SELECT 1 FROM public.health_checks WHERE app_id=a) THEN RAISE EXCEPTION 'Cascade failed'; END IF;
  RAISE NOTICE 'PASS V003: uptime 50%%, full/partial/empty coverage, invalid interval, status insert/update/delete, tie-break, FK, audit, cascade';
END $$;
-- Confirm all cached statuses agree with the original live view.
DO $$ BEGIN
  IF EXISTS(SELECT 1 FROM public.apps a JOIN public.v_app_current_status v ON v.app_id=a.id
    WHERE (a.current_status,a.current_checked_at) IS DISTINCT FROM (v.status,v.checked_at)) THEN
    RAISE EXCEPTION 'Cache differs from view';
  END IF;
  RAISE NOTICE 'PASS V003: cached status agrees with view';
END $$;
ROLLBACK;
