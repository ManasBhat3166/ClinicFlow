-- Disposable database only. All fixture rows roll back.
\set ON_ERROR_STOP on
BEGIN;
DO $$
DECLARE c bigint; c2 bigint; o bigint; r bigint; r2 bigint; e bigint;
BEGIN
  INSERT INTO public.clinics(name) VALUES('Synthetic staff clinic') RETURNING id INTO c;
  INSERT INTO public.clinics(name) VALUES('Synthetic other clinic') RETURNING id INTO c2;
  INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(c,'Synthetic owner','0000000000','OWNER',true) RETURNING id INTO o;
  INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(c,'Synthetic reception','0000000001','RECEPTION',true) RETURNING id INTO r;
  INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(c2,'Other reception','0000000001','RECEPTION',true) RETURNING id INTO r2;
  IF (SELECT session_version FROM public.users WHERE id=r)<>0 THEN RAISE EXCEPTION 'FAIL: initial version'; END IF;
  RAISE NOTICE 'PASS: new accounts start at session version zero';
  UPDATE public.users SET name='Synthetic renamed' WHERE id=r;
  IF (SELECT session_version FROM public.users WHERE id=r)<>0 THEN RAISE EXCEPTION 'FAIL: rename'; END IF;
  RAISE NOTICE 'PASS: name change does not revoke a session';
  UPDATE public.users SET password_hash='synthetic-only' WHERE id=r;
  IF (SELECT session_version FROM public.users WHERE id=r)<>1 THEN RAISE EXCEPTION 'FAIL: password change'; END IF;
  RAISE NOTICE 'PASS: password change revokes sessions';
  UPDATE public.users SET active=false WHERE id=r;
  IF (SELECT session_version FROM public.users WHERE id=r)<>2 THEN RAISE EXCEPTION 'FAIL: deactivate'; END IF;
  RAISE NOTICE 'PASS: deactivation revokes sessions';
  UPDATE public.users SET active=true WHERE id=r;
  IF (SELECT session_version FROM public.users WHERE id=r)<>3 THEN RAISE EXCEPTION 'FAIL: reactivate'; END IF;
  RAISE NOTICE 'PASS: reactivation does not resurrect sessions';
  UPDATE public.users SET mobile='0000000002' WHERE id=r;
  IF (SELECT session_version FROM public.users WHERE id=r)<>4 THEN RAISE EXCEPTION 'FAIL: mobile'; END IF;
  RAISE NOTICE 'PASS: mobile change revokes sessions';
  UPDATE public.users SET role='DOCTOR' WHERE id=r;
  IF (SELECT session_version FROM public.users WHERE id=r)<>5 THEN RAISE EXCEPTION 'FAIL: role'; END IF;
  RAISE NOTICE 'PASS: role change revokes sessions';
  UPDATE public.users SET role='RECEPTION' WHERE id=r;
  BEGIN
    UPDATE public.users SET session_version=0 WHERE id=r;
    RAISE EXCEPTION 'FAIL: version overwritten';
  EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: direct version overwrite rejected'; END;
  INSERT INTO public.staff_account_events(clinic_id,actor_id,target_id,action) VALUES(c,o,r,'CREATED') RETURNING id INTO e;
  RAISE NOTICE 'PASS: same-clinic owner event recorded';
  BEGIN
    INSERT INTO public.staff_account_events(clinic_id,actor_id,target_id,action) VALUES(c,o,r2,'PASSWORD_RESET');
    RAISE EXCEPTION 'FAIL: cross-clinic audit';
  EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: cross-clinic audit rejected'; END;
  BEGIN
    INSERT INTO public.staff_account_events(clinic_id,actor_id,target_id,action) VALUES(c,r,r,'PASSWORD_RESET');
    RAISE EXCEPTION 'FAIL: non-owner audit';
  EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: non-owner audit rejected'; END;
  BEGIN
    INSERT INTO public.staff_account_events(clinic_id,actor_id,target_id,action) VALUES(c,o,o,'PASSWORD_RESET');
    RAISE EXCEPTION 'FAIL: owner reset';
  EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: owner cannot be a staff reset target'; END;
  BEGIN
    UPDATE public.staff_account_events SET action='DEACTIVATED' WHERE id=e;
    RAISE EXCEPTION 'FAIL: audit modified';
  EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: audit update rejected'; END;
  BEGIN
    DELETE FROM public.staff_account_events WHERE id=e;
    RAISE EXCEPTION 'FAIL: audit deleted';
  EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: audit deletion rejected'; END;
END;
$$;
ROLLBACK;
