-- Run against a local/staging copy first. Apply before deploying the backend.
BEGIN;
CREATE SEQUENCE public.prescription_revision_seq AS integer;
CREATE TABLE public.prescriptions (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    visit_id bigint NOT NULL UNIQUE REFERENCES public.visits(id),
    status varchar(12) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','FINALIZED')),
    revision integer NOT NULL DEFAULT nextval('public.prescription_revision_seq') CHECK (revision > 0),
    follow_up_date date,
    general_instructions varchar(2000) NOT NULL DEFAULT '',
    clinic_name varchar(150),
    clinic_address text,
    clinic_phone varchar(15),
    doctor_name varchar(120),
    doctor_specialization varchar(120),
    patient_name varchar(120),
    issued_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK ((status = 'DRAFT' AND issued_at IS NULL)
        OR (status = 'FINALIZED' AND issued_at IS NOT NULL
            AND clinic_name IS NOT NULL AND doctor_name IS NOT NULL
            AND patient_name IS NOT NULL))
);
CREATE TABLE public.prescription_items (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    prescription_id bigint NOT NULL REFERENCES public.prescriptions(id) ON DELETE CASCADE,
    position integer NOT NULL CHECK (position BETWEEN 1 AND 20),
    medicine_name varchar(160) NOT NULL CHECK (btrim(medicine_name) <> ''),
    dosage varchar(100) NOT NULL CHECK (btrim(dosage) <> ''),
    frequency varchar(100) NOT NULL CHECK (btrim(frequency) <> ''),
    route varchar(100) NOT NULL CHECK (btrim(route) <> ''),
    duration varchar(100) NOT NULL CHECK (btrim(duration) <> ''),
    instructions varchar(500) NOT NULL DEFAULT '',
    UNIQUE (prescription_id, position)
);
CREATE INDEX idx_visits_doctor_patient_history
    ON public.visits (clinic_id, doctor_id, patient_id, visit_date DESC, id DESC);
-- Defense in depth: the application also checks this under its existing doctor lock.
CREATE FUNCTION public.prevent_visit_completion_with_draft() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.completed_at IS NULL AND NEW.completed_at IS NOT NULL
       AND EXISTS (SELECT 1 FROM public.prescriptions
                   WHERE visit_id = NEW.id AND status = 'DRAFT') THEN
        RAISE EXCEPTION 'Finalize or discard the prescription draft before completing the visit'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER clinicflow_prescription_completion_guard
BEFORE UPDATE OF completed_at ON public.visits
FOR EACH ROW EXECUTE FUNCTION public.prevent_visit_completion_with_draft();
COMMIT;
