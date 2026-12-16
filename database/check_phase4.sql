-- LOCAL / DISPOSABLE TEST DATABASE ONLY, after 004_prescriptions.sql.
-- All example rows are rolled back. Identity/sequence numbers may advance.
\set ON_ERROR_STOP on
BEGIN;
DO $$
DECLARE
  c bigint; u bigint; d bigint; p bigint; t bigint; v bigint; r bigint; t2 bigint; v2 bigint;
BEGIN
  INSERT INTO public.clinics(name) VALUES ('Phase 4 synthetic clinic') RETURNING id INTO c;
  INSERT INTO public.users(clinic_id,name,mobile,role,active)
      VALUES(c,'Synthetic doctor','0000000000','DOCTOR',true) RETURNING id INTO u;
  INSERT INTO public.doctors(clinic_id,user_id,name,active)
      VALUES(c,u,'Synthetic doctor',true) RETURNING id INTO d;
  INSERT INTO public.patients(clinic_id,name) VALUES(c,'Synthetic patient') RETURNING id INTO p;
  INSERT INTO public.tokens(clinic_id,patient_id,doctor_id,token_number,token_date,source,status)
      VALUES(c,p,d,1,CURRENT_DATE,'WALK_IN','IN_PROGRESS') RETURNING id INTO t;
  INSERT INTO public.visits(clinic_id,token_id,patient_id,doctor_id,started_at)
      VALUES(c,t,p,d,now()) RETURNING id INTO v;
  INSERT INTO public.prescriptions(visit_id) VALUES(v) RETURNING id INTO r;
  INSERT INTO public.prescription_items(prescription_id,position,medicine_name,dosage,frequency,route,duration)
      VALUES(r,1,'TEST ONLY','TEST','TEST','TEST','TEST');
  BEGIN
    INSERT INTO public.prescriptions(visit_id) VALUES(v);
    RAISE EXCEPTION 'FAIL: duplicate prescription accepted';
  EXCEPTION WHEN unique_violation THEN
    RAISE NOTICE 'PASS: one prescription per visit';
  END;
  BEGIN
    INSERT INTO public.prescription_items(prescription_id,position,medicine_name,dosage,frequency,route,duration)
        VALUES(r,21,'TEST','TEST','TEST','TEST','TEST');
    RAISE EXCEPTION 'FAIL: invalid medicine position accepted';
  EXCEPTION WHEN check_violation THEN
    RAISE NOTICE 'PASS: invalid medicine position rejected';
  END;
  BEGIN
    UPDATE public.visits SET completed_at=now() WHERE id=v;
    RAISE EXCEPTION 'FAIL: visit completed with draft';
  EXCEPTION WHEN check_violation THEN
    RAISE NOTICE 'PASS: draft blocks completion';
  END;
  UPDATE public.prescriptions SET status='FINALIZED',issued_at=now(),clinic_name='Synthetic clinic',
      doctor_name='Synthetic doctor',patient_name='Synthetic patient' WHERE id=r;
  UPDATE public.visits SET completed_at=now() WHERE id=v;
  UPDATE public.tokens SET status='COMPLETED' WHERE id=t;
  IF NOT EXISTS (SELECT 1 FROM public.visits WHERE id=v AND completed_at IS NOT NULL)
    THEN RAISE EXCEPTION 'FAIL: finalized visit not completed'; END IF;
  RAISE NOTICE 'PASS: finalized prescription permits completion';
  INSERT INTO public.tokens(clinic_id,patient_id,doctor_id,token_number,token_date,source,status)
      VALUES(c,p,d,2,CURRENT_DATE,'WALK_IN','IN_PROGRESS') RETURNING id INTO t2;
  INSERT INTO public.visits(clinic_id,token_id,patient_id,doctor_id,started_at)
      VALUES(c,t2,p,d,now()) RETURNING id INTO v2;
  UPDATE public.visits SET completed_at=now() WHERE id=v2;
  RAISE NOTICE 'PASS: visit without a prescription can complete';
END;
$$;
ROLLBACK;
