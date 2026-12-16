-- Phase 5: apply once, after 004_prescriptions.sql, on a disposable database first.
BEGIN;
ALTER TABLE public.tokens DROP CONSTRAINT tokens_source_check;
ALTER TABLE public.tokens ADD CONSTRAINT tokens_source_check
    CHECK (source IN ('WALK_IN','ONLINE','APPOINTMENT'));

CREATE TABLE public.appointments (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    clinic_id bigint NOT NULL REFERENCES public.clinics(id),
    doctor_id bigint NOT NULL REFERENCES public.doctors(id),
    patient_id bigint NOT NULL REFERENCES public.patients(id),
    appointment_date date NOT NULL,
    appointment_time time without time zone NOT NULL,
    status varchar(16) NOT NULL DEFAULT 'BOOKED'
        CHECK (status IN ('BOOKED','CHECKED_IN','CANCELLED','NO_SHOW')),
    token_id bigint UNIQUE REFERENCES public.tokens(id),
    reason varchar(200) NOT NULL DEFAULT '',
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_by bigint NOT NULL REFERENCES public.users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (extract(minute FROM appointment_time)::integer % 15 = 0
           AND extract(second FROM appointment_time) = 0
           AND extract(hour FROM appointment_time) < 24),
    CHECK ((status = 'CHECKED_IN') = (token_id IS NOT NULL))
);
-- Fixed, non-overlapping fifteen-minute booking slots.
CREATE UNIQUE INDEX uq_appointment_doctor_slot
    ON public.appointments (clinic_id, doctor_id, appointment_date, appointment_time)
    WHERE status IN ('BOOKED','CHECKED_IN');
CREATE UNIQUE INDEX uq_appointment_patient_slot
    ON public.appointments (clinic_id, patient_id, appointment_date, appointment_time)
    WHERE status IN ('BOOKED','CHECKED_IN');
CREATE INDEX idx_appointment_clinic_day
    ON public.appointments (clinic_id, appointment_date, appointment_time, id);

-- Protect check-in links and clinic isolation even if a write bypasses the API.
CREATE FUNCTION public.validate_appointment_links() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM public.doctors WHERE id=NEW.doctor_id AND clinic_id=NEW.clinic_id)
        OR NOT EXISTS (SELECT 1 FROM public.patients WHERE id=NEW.patient_id AND clinic_id=NEW.clinic_id)
        OR NOT EXISTS (SELECT 1 FROM public.users WHERE id=NEW.created_by AND clinic_id=NEW.clinic_id) THEN
        RAISE EXCEPTION 'Appointment references must belong to the same clinic' USING ERRCODE='23514';
    END IF;
    IF NEW.token_id IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM public.tokens t WHERE t.id=NEW.token_id
            AND t.clinic_id=NEW.clinic_id AND t.doctor_id=NEW.doctor_id AND t.patient_id=NEW.patient_id
            AND t.token_date=NEW.appointment_date AND t.source='APPOINTMENT') THEN
        RAISE EXCEPTION 'Appointment token must match its clinic, doctor, patient and date' USING ERRCODE='23514';
    END IF;
    IF TG_OP='UPDATE' THEN
        IF OLD.status <> 'BOOKED' AND
            ROW(NEW.clinic_id,NEW.doctor_id,NEW.patient_id,NEW.appointment_date,NEW.appointment_time,NEW.status,NEW.token_id)
            IS DISTINCT FROM
            ROW(OLD.clinic_id,OLD.doctor_id,OLD.patient_id,OLD.appointment_date,OLD.appointment_time,OLD.status,OLD.token_id)
        THEN
            RAISE EXCEPTION 'Only booked appointments can be changed' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER clinicflow_appointment_links
BEFORE INSERT OR UPDATE ON public.appointments
FOR EACH ROW EXECUTE FUNCTION public.validate_appointment_links();
COMMIT;
