-- Run ONLY on a disposable local test database after 006_billing.sql.
-- Synthetic rows are rolled back. Identity sequences can advance.
\set ON_ERROR_STOP on
BEGIN;
DO $$
DECLARE
 c bigint; c2 bigint; owner_id bigint; reception_id bigint; foreign_user bigint; du bigint;
 d bigint; p bigint; t bigint; t2 bigint; t3 bigint; v bigint; v2 bigint; v3 bigint; b bigint; b2 bigint; b3 bigint;
BEGIN
 INSERT INTO public.clinics(name) VALUES('Phase 6 synthetic clinic') RETURNING id INTO c;
 INSERT INTO public.clinics(name) VALUES('Phase 6 foreign clinic') RETURNING id INTO c2;
 INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(c,'Synthetic owner','0000000601','OWNER',true) RETURNING id INTO owner_id;
 INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(c,'Synthetic reception','0000000602','RECEPTION',true) RETURNING id INTO reception_id;
 INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(c2,'Foreign owner','0000000603','OWNER',true) RETURNING id INTO foreign_user;
 INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(c,'Synthetic doctor','0000000604','DOCTOR',true) RETURNING id INTO du;
 INSERT INTO public.doctors(clinic_id,user_id,name,active) VALUES(c,du,'Synthetic doctor',true) RETURNING id INTO d;
 INSERT INTO public.patients(clinic_id,name) VALUES(c,'Synthetic patient') RETURNING id INTO p;
 INSERT INTO public.tokens(clinic_id,doctor_id,patient_id,token_number,token_date,source,status)
   VALUES(c,d,p,1,CURRENT_DATE,'WALK_IN','COMPLETED') RETURNING id INTO t;
 INSERT INTO public.tokens(clinic_id,doctor_id,patient_id,token_number,token_date,source,status)
   VALUES(c,d,p,2,CURRENT_DATE,'APPOINTMENT','IN_PROGRESS') RETURNING id INTO t2;
 INSERT INTO public.tokens(clinic_id,doctor_id,patient_id,token_number,token_date,source,status)
   VALUES(c,d,p,3,CURRENT_DATE,'WALK_IN','COMPLETED') RETURNING id INTO t3;
 INSERT INTO public.visits(clinic_id,patient_id,doctor_id,token_id,started_at,completed_at)
   VALUES(c,p,d,t,now(),now()) RETURNING id INTO v;
 INSERT INTO public.visits(clinic_id,patient_id,doctor_id,token_id,started_at)
   VALUES(c,p,d,t2,now()) RETURNING id INTO v2;
 INSERT INTO public.visits(clinic_id,patient_id,doctor_id,token_id,started_at,completed_at)
   VALUES(c,p,d,t3,now(),now()) RETURNING id INTO v3;

 INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,subtotal_paise,discount_paise,created_by)
 VALUES(c,v,p,d,'Synthetic clinic','Patient','Doctor',CURRENT_DATE,65000,5000,reception_id) RETURNING id INTO b;
 INSERT INTO public.bill_items(bill_id,position,description,quantity,unit_paise) VALUES
 (b,1,'Consultation fee',1,50000),(b,2,'Test additional charge',3,5000);
 SET CONSTRAINTS ALL IMMEDIATE;
 IF NOT EXISTS(SELECT 1 FROM public.bills WHERE id=b AND status='UNPAID' AND total_paise=60000) THEN
   RAISE EXCEPTION 'FAIL: exact amount or initial status'; END IF;
 RAISE NOTICE 'PASS: issued bill and exact paise total';
 SET CONSTRAINTS ALL DEFERRED;
 BEGIN
   INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,subtotal_paise,created_by)
   VALUES(c,v,p,d,'Synthetic clinic','Patient','Doctor',CURRENT_DATE,10000,reception_id);
   RAISE EXCEPTION 'FAIL: duplicate live bill accepted';
 EXCEPTION WHEN unique_violation THEN RAISE NOTICE 'PASS: duplicate live bill rejected'; END;
 BEGIN
   INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,subtotal_paise,created_by)
   VALUES(c,v2,p,d,'Synthetic clinic','Patient','Doctor',CURRENT_DATE,10000,reception_id);
   RAISE EXCEPTION 'FAIL: incomplete consultation billed';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: incomplete consultation rejected'; END;
 BEGIN
   INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,subtotal_paise,created_by)
   VALUES(c2,v,p,d,'Other clinic','Patient','Doctor',CURRENT_DATE,10000,foreign_user);
   RAISE EXCEPTION 'FAIL: cross-clinic visit billed';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: cross-clinic consultation rejected'; END;
 BEGIN
   INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,subtotal_paise,created_by)
   VALUES(c,v3,p,d,'Synthetic clinic','Patient','Doctor',CURRENT_DATE,10000,du);
   RAISE EXCEPTION 'FAIL: doctor can create bill';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: unauthorized creator rejected'; END;
 BEGIN
   INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,subtotal_paise,discount_paise,created_by)
   VALUES(c,v3,p,d,'Synthetic clinic','Patient','Doctor',CURRENT_DATE,10000,10000,reception_id);
   RAISE EXCEPTION 'FAIL: zero total bill accepted';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: invalid discount rejected'; END;
 BEGIN
   INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,subtotal_paise,created_by)
   VALUES(c,v3,p,d,'Synthetic clinic','Patient','Doctor',CURRENT_DATE,10000,reception_id) RETURNING id INTO b2;
   INSERT INTO public.bill_items(bill_id,position,description,quantity,unit_paise) VALUES(b2,1,'Consultation fee',1,9000);
   SET CONSTRAINTS ALL IMMEDIATE;
   RAISE EXCEPTION 'FAIL: inconsistent subtotal accepted';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: mismatched subtotal rejected at constraint check'; END;
 SET CONSTRAINTS ALL DEFERRED;
 BEGIN
   UPDATE public.bill_items SET unit_paise=60000 WHERE bill_id=b AND position=1;
   RAISE EXCEPTION 'FAIL: line edit accepted';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: issued line items immutable'; END;
 BEGIN
   UPDATE public.bills SET subtotal_paise=70000 WHERE id=b;
   RAISE EXCEPTION 'FAIL: issued subtotal editable';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: issued amounts immutable'; END;
 BEGIN
   UPDATE public.bills SET status='PAID',revision=revision+1,payment_method='UPI',paid_at=now(),paid_by=foreign_user WHERE id=b;
   RAISE EXCEPTION 'FAIL: cross-clinic payment accepted';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: cross-clinic payment rejected'; END;
 UPDATE public.bills SET status='PAID',revision=revision+1,payment_method='UPI',payment_reference='TEST-REF',paid_at=now(),paid_by=reception_id WHERE id=b;
 IF NOT EXISTS(SELECT 1 FROM public.bills WHERE id=b AND status='PAID' AND paid_at IS NOT NULL AND revision=2) THEN
   RAISE EXCEPTION 'FAIL: payment not recorded'; END IF;
 RAISE NOTICE 'PASS: authorized full payment recorded';
 BEGIN
   UPDATE public.bills SET status='PAID',revision=revision+1,payment_method='CASH' WHERE id=b;
   RAISE EXCEPTION 'FAIL: duplicate payment accepted';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: duplicate payment rejected'; END;
 BEGIN
   UPDATE public.bills SET status='VOID',revision=revision+1,void_reason='Test',voided_at=now(),voided_by=owner_id,
     payment_method=NULL,payment_reference=NULL,paid_at=NULL,paid_by=NULL WHERE id=b;
   RAISE EXCEPTION 'FAIL: paid receipt voided';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: paid receipt cannot be voided'; END;

 INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,subtotal_paise,created_by)
 VALUES(c,v3,p,d,'Synthetic clinic','Patient','Doctor',CURRENT_DATE,10000,reception_id) RETURNING id INTO b2;
 INSERT INTO public.bill_items(bill_id,position,description,quantity,unit_paise) VALUES(b2,1,'Consultation fee',1,10000);
 BEGIN
   UPDATE public.bills SET status='VOID',revision=revision+1,void_reason='Test',voided_at=now(),voided_by=reception_id WHERE id=b2;
   RAISE EXCEPTION 'FAIL: receptionist voided bill';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: void restricted to owner'; END;
 UPDATE public.bills SET status='VOID',revision=revision+1,void_reason='Synthetic correction',voided_at=now(),voided_by=owner_id WHERE id=b2;
 INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,subtotal_paise,created_by)
 VALUES(c,v3,p,d,'Synthetic clinic','Patient','Doctor',CURRENT_DATE,12000,reception_id) RETURNING id INTO b3;
 INSERT INTO public.bill_items(bill_id,position,description,quantity,unit_paise) VALUES(b3,1,'Consultation fee',1,12000);
 IF NOT EXISTS(SELECT 1 FROM public.bills WHERE id=b2 AND status='VOID') THEN RAISE EXCEPTION 'FAIL: void disappeared'; END IF;
 RAISE NOTICE 'PASS: owner void preserves history and releases visit for correction';
 BEGIN
   DELETE FROM public.bills WHERE id=b2;
   RAISE EXCEPTION 'FAIL: bill deleted';
 EXCEPTION WHEN check_violation THEN RAISE NOTICE 'PASS: bill history cannot be deleted'; END;
 SET CONSTRAINTS ALL IMMEDIATE;
END $$;
ROLLBACK;
