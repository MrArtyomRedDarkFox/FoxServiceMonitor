-- Run ONLY on the test copy; test data are rolled back.
BEGIN;
DO $$
DECLARE u text := 'pp_test_' || txid_current(); a bigint; s text; n integer;
BEGIN
    INSERT INTO public.users(username,password_hash,role) VALUES (u,'not-a-login-hash','USER');
    INSERT INTO public.apps(name,health_url,created_by) VALUES (u,'http://demo:8081/actuator/health',u) RETURNING id INTO a;
    SELECT status INTO s FROM public.v_app_current_status WHERE app_id=a;
    IF s IS DISTINCT FROM 'UNKNOWN' THEN RAISE EXCEPTION 'Expected UNKNOWN, got %', s; END IF;
    INSERT INTO public.health_checks(app_id,status,reason,http_status,response_ms,checked_at)
    VALUES (a,'UP','OK',200,15,now()),(a,'DOWN','SERVICE_DOWN',503,20,now()+interval '1 second');
    SELECT status INTO s FROM public.v_app_current_status WHERE app_id=a;
    IF s IS DISTINCT FROM 'DOWN' THEN RAISE EXCEPTION 'Expected DOWN, got %',s; END IF;
    UPDATE public.apps SET name=u||'_updated' WHERE id=a;
    BEGIN
        INSERT INTO public.health_checks(app_id,status,reason,response_ms,checked_at) VALUES (a,'BAD','OK',1,now());
        RAISE EXCEPTION 'Expected check violation';
    EXCEPTION WHEN check_violation THEN NULL;
    END;
    DELETE FROM public.apps WHERE id=a;
    IF EXISTS (SELECT 1 FROM public.health_checks WHERE app_id=a) THEN RAISE EXCEPTION 'Cascade failed'; END IF;
    SELECT count(*) INTO n FROM public.audit_log WHERE entity_id=a AND table_name='apps';
    IF n <> 3 THEN RAISE EXCEPTION 'Expected 3 audit rows, got %',n; END IF;
    RAISE NOTICE 'PASS: UNKNOWN, latest status, CHECK, cascade, INSERT/UPDATE/DELETE audit';
END;
$$;
ROLLBACK;
