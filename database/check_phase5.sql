-- LOCAL / DISPOSABLE TEST DATABASE ONLY, after 005_appointments.sql.
-- Test rows are rolled back; identities can advance.
\set ON_ERROR_STOP on
BEGIN;
DO $$
DECLARE
    c bigint; c2 bigint; u bigint; du bigint; du2 bigint; d bigint; d2 bigint; p bigint; p2 bigint; p3 bigint;
    a bigint; t bigint; wrong_t bigint; day date := CURRENT_DATE+1;
BEGIN
    INSERT INTO public.clinics(name) VALUES ('Phase 5 test clinic') RETURNING id INTO c;
    INSERT INTO public.clinics(name) VALUES ('Phase 5 second clinic') RETURNING id INTO c2;
    INSERT INTO public.users(clinic_id,name,mobile,role,active)
        VALUES(c,'Synthetic staff','0000000501','RECEPTION',true) RETURNING id INTO u;
    INSERT INTO public.users(clinic_id,name,mobile,role,active)
        VALUES(c,'Synthetic doctor 1','0000000502','DOCTOR',true) RETURNING id INTO du;
    INSERT INTO public.users(clinic_id,name,mobile,role,active)
        VALUES(c,'Synthetic doctor 2','0000000503','DOCTOR',true) RETURNING id INTO du2;
    INSERT INTO public.doctors(clinic_id,user_id,name,active) VALUES(c,du,'Synthetic doctor 1',true) RETURNING id INTO d;
    INSERT INTO public.doctors(clinic_id,user_id,name,active) VALUES(c,du2,'Synthetic doctor 2',true) RETURNING id INTO d2;
    INSERT INTO public.patients(clinic_id,name) VALUES(c,'Synthetic patient 1') RETURNING id INTO p;
    INSERT INTO public.patients(clinic_id,name) VALUES(c,'Synthetic patient 2') RETURNING id INTO p2;
    INSERT INTO public.patients(clinic_id,name) VALUES(c2,'Other clinic patient') RETURNING id INTO p3;
    INSERT INTO public.appointments(clinic_id,doctor_id,patient_id,appointment_date,appointment_time,created_by)
        VALUES(c,d,p,day,'10:00',u) RETURNING id INTO a;
    RAISE NOTICE 'PASS: appointment created';
    BEGIN
        INSERT INTO public.appointments(clinic_id,doctor_id,patient_id,appointment_date,appointment_time,created_by)
            VALUES(c,d,p2,day,'10:00',u);
        RAISE EXCEPTION 'FAIL: doctor double-booked';
    EXCEPTION WHEN unique_violation THEN RAISE NOTICE 'PASS: doctor double-booking rejected'; END;
    BEGIN
        INSERT INTO public.appointments(clinic_id,doctor_id,patient_id,appointment_date,appointment_time,created_by)
            VALUES(c,d2,p,day,'10:00',u);
        RAISE EXCEPTION 'FAIL: patient double-booked';
    EXCEPTION WHEN unique_violation THEN RAISE NOTICE 'PASS: patient double-booking rejected'; END;
    BEGIN
        INSERT INTO public.appointments(clinic_id,doctor_id,patient_id,appointment_date,appointment_time,created_by)
            VALUES(c,d,p2,day,'10:07',u);
        RAISE EXCEPTION 'FAIL: off-grid time accepted';
    EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: off-grid time rejected'; END;
    BEGIN
        INSERT INTO public.appointments(clinic_id,doctor_id,patient_id,appointment_date,appointment_time,created_by)
            VALUES(c,d,p3,day,'10:15',u);
        RAISE EXCEPTION 'FAIL: foreign clinic patient accepted';
    EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: cross-clinic patient rejected'; END;
    UPDATE public.appointments SET appointment_time='10:15',revision=revision+1 WHERE id=a;
    INSERT INTO public.appointments(clinic_id,doctor_id,patient_id,appointment_date,appointment_time,created_by)
        VALUES(c,d,p2,day,'10:00',u);
    RAISE NOTICE 'PASS: rescheduling releases previous slot';
    UPDATE public.appointments SET status='CANCELLED' WHERE id=a;
    INSERT INTO public.appointments(clinic_id,doctor_id,patient_id,appointment_date,appointment_time,created_by)
        VALUES(c,d,p,day,'10:15',u) RETURNING id INTO a;
    RAISE NOTICE 'PASS: cancellation releases slot';
    BEGIN
        UPDATE public.appointments SET status='CHECKED_IN' WHERE id=a;
        RAISE EXCEPTION 'FAIL: check-in without token accepted';
    EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: check-in requires a token'; END;
    INSERT INTO public.tokens(clinic_id,patient_id,doctor_id,token_number,token_date,source,status)
        VALUES(c,p2,d,1,day,'WALK_IN','WAITING') RETURNING id INTO wrong_t;
    BEGIN
        UPDATE public.appointments SET status='CHECKED_IN',token_id=wrong_t WHERE id=a;
        RAISE EXCEPTION 'FAIL: wrong token accepted';
    EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: mismatched token rejected'; END;
    INSERT INTO public.tokens(clinic_id,patient_id,doctor_id,token_number,token_date,source,status)
        VALUES(c,p,d,2,day,'APPOINTMENT','WAITING') RETURNING id INTO t;
    UPDATE public.appointments SET status='CHECKED_IN',token_id=t WHERE id=a;
    RAISE NOTICE 'PASS: appointment check-in linked to queue';
    UPDATE public.tokens SET status='COMPLETED' WHERE id=t;
    IF NOT EXISTS (SELECT 1 FROM public.appointments a1 JOIN public.tokens t1 ON t1.id=a1.token_id
          WHERE a1.id=a AND t1.status='COMPLETED') THEN RAISE EXCEPTION 'FAIL: completion link missing'; END IF;
    RAISE NOTICE 'PASS: completed token remains linked to appointment';
    BEGIN
        UPDATE public.appointments SET appointment_time='11:00' WHERE id=a;
        RAISE EXCEPTION 'FAIL: checked-in appointment rescheduled';
    EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: checked-in appointment immutable'; END;
END;
$$;
ROLLBACK;
