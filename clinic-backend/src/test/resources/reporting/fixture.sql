-- Synthetic report records for the disposable Phase 7 test database only.
-- Execute within an explicit transaction with Asia/Kolkata session timezone.
-- All inserted rows must be rolled back.
DO $$
DECLARE
 c bigint; other_c bigint; owner_id bigint; other_owner bigint; du1 bigint; du2 bigint; du3 bigint;
 d1 bigint; d2 bigint; d3 bigint; p1 bigint; p2 bigint; p3 bigint;
 t bigint[]:=ARRAY[]::bigint[]; v bigint[]:=ARRAY[]::bigint[];
 r record; tid bigint; vid bigint; bill bigint; author_id bigint;
BEGIN
 CREATE TEMP TABLE report_fixture_ids(clinic bigint,owner_id bigint,other_clinic bigint,other_owner bigint,doctor1 bigint,doctor2 bigint) ON COMMIT DROP;
 INSERT INTO public.clinics(name) VALUES('Phase 7 synthetic clinic A') RETURNING id INTO c;
 INSERT INTO public.clinics(name) VALUES('Phase 7 synthetic clinic B') RETURNING id INTO other_c;
 INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(c,'Synthetic owner','0000000701','OWNER',true) RETURNING id INTO owner_id;
 INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(other_c,'Other owner','0000000702','OWNER',true) RETURNING id INTO other_owner;
 INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(c,'Doctor A','0000000703','DOCTOR',true) RETURNING id INTO du1;
 INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(c,'Doctor B','0000000704','DOCTOR',true) RETURNING id INTO du2;
 INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(other_c,'Foreign doctor','0000000705','DOCTOR',true) RETURNING id INTO du3;
 INSERT INTO public.doctors(clinic_id,user_id,name,active) VALUES(c,du1,'Doctor A',true) RETURNING id INTO d1;
 INSERT INTO public.doctors(clinic_id,user_id,name,active) VALUES(c,du2,'Doctor B',true) RETURNING id INTO d2;
 INSERT INTO public.doctors(clinic_id,user_id,name,active) VALUES(other_c,du3,'Foreign doctor',true) RETURNING id INTO d3;
 INSERT INTO public.patients(clinic_id,name) VALUES(c,'Synthetic patient 1') RETURNING id INTO p1;
 INSERT INTO public.patients(clinic_id,name) VALUES(c,'Synthetic patient 2') RETURNING id INTO p2;
 INSERT INTO public.patients(clinic_id,name) VALUES(other_c,'Foreign patient') RETURNING id INTO p3;

 FOR r IN SELECT * FROM (VALUES
   (1,c,d1,p1,DATE '2026-12-13','WALK_IN','COMPLETED'),
   (2,c,d1,p1,DATE '2026-12-14','WALK_IN','COMPLETED'),
   (3,c,d2,p1,DATE '2026-12-14','APPOINTMENT','COMPLETED'),
   (4,c,d1,p1,DATE '2026-12-15','APPOINTMENT','WAITING'),
   (5,c,d1,p2,DATE '2026-12-15','WALK_IN','CANCELLED'),
   (6,c,d1,p2,DATE '2026-12-15','WALK_IN','NO_SHOW'),
   (7,c,d1,p2,DATE '2026-12-16','APPOINTMENT','COMPLETED'),
   (8,c,d2,p2,DATE '2026-12-13','WALK_IN','COMPLETED'),
   (9,other_c,d3,p3,DATE '2026-12-14','APPOINTMENT','COMPLETED')
 ) AS x(idx,clinic_id,doctor_id,patient_id,day,source,status) LOOP
   INSERT INTO public.tokens(clinic_id,doctor_id,patient_id,token_date,token_number,source,status)
   VALUES(r.clinic_id,r.doctor_id,r.patient_id,r.day,r.idx,r.source,r.status) RETURNING id INTO tid;
   t[r.idx]:=tid;
   IF r.status='COMPLETED' THEN
     INSERT INTO public.visits(clinic_id,doctor_id,patient_id,token_id,visit_date,started_at,completed_at)
     VALUES(r.clinic_id,r.doctor_id,r.patient_id,tid,r.day+TIME '09:30',r.day+TIME '09:30',r.day+TIME '10:00') RETURNING id INTO vid;
     v[r.idx]:=vid;
   END IF;
 END LOOP;

 INSERT INTO public.appointments(clinic_id,doctor_id,patient_id,appointment_date,appointment_time,status,token_id,created_by) VALUES
   (c,d2,p1,DATE '2026-12-14',TIME '09:30','CHECKED_IN',t[3],owner_id),
   (c,d1,p1,DATE '2026-12-15',TIME '09:30','CHECKED_IN',t[4],owner_id),
   (c,d1,p2,DATE '2026-12-16',TIME '09:30','CHECKED_IN',t[7],owner_id),
   (c,d1,p2,DATE '2026-12-14',TIME '10:00','CANCELLED',NULL,owner_id),
   (c,d2,p2,DATE '2026-12-15',TIME '10:00','NO_SHOW',NULL,owner_id),
   (c,d2,p2,DATE '2026-12-16',TIME '11:00','BOOKED',NULL,owner_id),
   (other_c,d3,p3,DATE '2026-12-14',TIME '09:30','CHECKED_IN',t[9],other_owner);

 FOR r IN SELECT * FROM (VALUES
   -- Payment exactly at the inclusive lower IST boundary (previous UTC day).
   (1,DATE '2026-12-13',25000,0,'PAID','CASH',TIMESTAMPTZ '2026-12-13 18:30:00+00'),
   (2,DATE '2026-12-14',52001,2000,'PAID','UPI',TIMESTAMPTZ '2026-12-15 08:00:00+05:30'),
   -- Payment exactly at the exclusive upper IST boundary.
   (3,DATE '2026-12-14',30000,0,'PAID','CARD',TIMESTAMPTZ '2026-12-16 18:30:00+00'),
   (7,DATE '2026-12-16',10000,0,'VOID',NULL,NULL),
   (7,DATE '2026-12-16',12000,0,'UNPAID',NULL,NULL),
   (8,DATE '2026-12-13',15000,0,'UNPAID',NULL,NULL),
   (9,DATE '2026-12-14',999999,0,'PAID','CARD',TIMESTAMPTZ '2026-12-14 12:00:00+05:30')
 ) AS x(idx,issued,subtotal,discount,state,method,payment_time) LOOP
   author_id:=CASE WHEN r.idx=9 THEN other_owner ELSE owner_id END;
   INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,
     subtotal_paise,discount_paise,created_by,issued_date,created_at)
   SELECT vs.clinic_id,vs.id,vs.patient_id,vs.doctor_id,cl.name,p.name,d.name,vs.completed_at::date,
     r.subtotal,r.discount,author_id,r.issued,r.issued+TIME '10:15'
   FROM public.visits vs JOIN public.clinics cl ON cl.id=vs.clinic_id
     JOIN public.patients p ON p.id=vs.patient_id JOIN public.doctors d ON d.id=vs.doctor_id
   WHERE vs.id=v[r.idx] RETURNING id INTO bill;
   INSERT INTO public.bill_items(bill_id,position,description,quantity,unit_paise)
   VALUES(bill,1,'Consultation fee',1,r.subtotal);
   IF r.state='PAID' THEN
     UPDATE public.bills SET status='PAID',revision=2,payment_method=r.method,paid_at=r.payment_time,paid_by=author_id WHERE id=bill;
   ELSIF r.state='VOID' THEN
     UPDATE public.bills SET status='VOID',revision=2,void_reason='Synthetic correction',voided_at=r.issued+TIME '10:30',voided_by=author_id WHERE id=bill;
   END IF;
 END LOOP;

 UPDATE public.doctors SET active=false WHERE id=d2;
 INSERT INTO report_fixture_ids VALUES(c,owner_id,other_c,other_owner,d1,d2);
END $$;
