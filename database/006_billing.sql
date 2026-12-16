-- Phase 6: additive migration after 005_appointments.sql.
-- Apply once to a disposable database first. No existing table or workflow is changed.
BEGIN;
CREATE TABLE public.bills (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    clinic_id bigint NOT NULL REFERENCES public.clinics(id),
    visit_id bigint NOT NULL REFERENCES public.visits(id),
    patient_id bigint NOT NULL REFERENCES public.patients(id),
    doctor_id bigint NOT NULL REFERENCES public.doctors(id),
    clinic_name varchar(150) NOT NULL,
    clinic_address text,
    clinic_phone varchar(15),
    patient_name varchar(120) NOT NULL,
    doctor_name varchar(150) NOT NULL,
    consultation_date date NOT NULL,
    subtotal_paise bigint NOT NULL CHECK(subtotal_paise BETWEEN 1 AND 100000000),
    discount_paise bigint NOT NULL DEFAULT 0 CHECK(discount_paise >= 0 AND discount_paise < subtotal_paise),
    total_paise bigint GENERATED ALWAYS AS (subtotal_paise-discount_paise) STORED,
    status varchar(12) NOT NULL DEFAULT 'UNPAID' CHECK(status IN ('UNPAID','PAID','VOID')),
    revision integer NOT NULL DEFAULT 1 CHECK(revision>0),
    created_by bigint NOT NULL REFERENCES public.users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    issued_date date NOT NULL DEFAULT CURRENT_DATE,
    payment_method varchar(8) CHECK(payment_method IN ('CASH','UPI','CARD')),
    payment_reference varchar(80),
    paid_at timestamptz,
    paid_by bigint REFERENCES public.users(id),
    void_reason varchar(200),
    voided_at timestamptz,
    voided_by bigint REFERENCES public.users(id),
    CHECK (
        (status='UNPAID' AND payment_method IS NULL AND payment_reference IS NULL
            AND paid_at IS NULL AND paid_by IS NULL AND void_reason IS NULL AND voided_at IS NULL AND voided_by IS NULL)
        OR (status='PAID' AND payment_method IS NOT NULL AND paid_at IS NOT NULL AND paid_by IS NOT NULL
            AND void_reason IS NULL AND voided_at IS NULL AND voided_by IS NULL)
        OR (status='VOID' AND payment_method IS NULL AND payment_reference IS NULL AND paid_at IS NULL AND paid_by IS NULL
            AND void_reason IS NOT NULL AND btrim(void_reason) <> '' AND voided_at IS NOT NULL AND voided_by IS NOT NULL)
    )
);
-- One live bill per completed visit; an explicitly voided unpaid bill may be replaced.
CREATE UNIQUE INDEX uq_bill_live_visit ON public.bills(visit_id) WHERE status <> 'VOID';
CREATE INDEX idx_bills_clinic_issue ON public.bills(clinic_id,issued_date,id DESC);
CREATE INDEX idx_bills_clinic_patient ON public.bills(clinic_id,patient_id,id DESC);

CREATE TABLE public.bill_items (
    bill_id bigint NOT NULL REFERENCES public.bills(id),
    position integer NOT NULL CHECK(position BETWEEN 1 AND 11),
    description varchar(120) NOT NULL CHECK(btrim(description)<>''),
    quantity integer NOT NULL CHECK(quantity BETWEEN 1 AND 100),
    unit_paise bigint NOT NULL CHECK(unit_paise BETWEEN 1 AND 100000000),
    line_total_paise bigint GENERATED ALWAYS AS (quantity*unit_paise) STORED,
    PRIMARY KEY(bill_id,position),
    CHECK(position<>1 OR (description='Consultation fee' AND quantity=1))
);

CREATE FUNCTION public.guard_bill() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' THEN
        RAISE EXCEPTION 'Bill history cannot be deleted' USING ERRCODE='23514';
    END IF;
    IF TG_OP='INSERT' THEN
        IF NEW.status<>'UNPAID' OR NEW.revision<>1 THEN
            RAISE EXCEPTION 'New bill must be unpaid' USING ERRCODE='23514';
        END IF;
        IF NOT EXISTS (
            SELECT 1 FROM public.visits v JOIN public.tokens t ON t.id=v.token_id AND t.clinic_id=v.clinic_id
                AND t.doctor_id=v.doctor_id AND t.patient_id=v.patient_id
            JOIN public.doctors d ON d.id=v.doctor_id AND d.clinic_id=v.clinic_id
            JOIN public.patients p ON p.id=v.patient_id AND p.clinic_id=v.clinic_id
            WHERE v.id=NEW.visit_id AND v.clinic_id=NEW.clinic_id AND v.patient_id=NEW.patient_id
                AND v.doctor_id=NEW.doctor_id AND v.completed_at IS NOT NULL AND t.status='COMPLETED'
                AND v.completed_at::date=NEW.consultation_date
        ) THEN
            RAISE EXCEPTION 'Bill requires a matching completed consultation' USING ERRCODE='23514';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM public.users u WHERE u.id=NEW.created_by AND u.clinic_id=NEW.clinic_id
                       AND u.active=true AND u.role IN ('OWNER','RECEPTION')) THEN
            RAISE EXCEPTION 'Bill creator must be authorized clinic staff' USING ERRCODE='23514';
        END IF;
    ELSE
        IF OLD.status<>'UNPAID' OR NEW.status NOT IN ('PAID','VOID') OR NEW.revision<>OLD.revision+1
            OR ROW(NEW.id,NEW.clinic_id,NEW.visit_id,NEW.patient_id,NEW.doctor_id,
                NEW.clinic_name,NEW.clinic_address,NEW.clinic_phone,NEW.patient_name,NEW.doctor_name,NEW.consultation_date,
                NEW.subtotal_paise,NEW.discount_paise,NEW.created_by,NEW.created_at,NEW.issued_date)
                IS DISTINCT FROM ROW(OLD.id,OLD.clinic_id,OLD.visit_id,OLD.patient_id,OLD.doctor_id,
                OLD.clinic_name,OLD.clinic_address,OLD.clinic_phone,OLD.patient_name,OLD.doctor_name,OLD.consultation_date,
                OLD.subtotal_paise,OLD.discount_paise,OLD.created_by,OLD.created_at,OLD.issued_date) THEN
            RAISE EXCEPTION 'Issued bill is immutable; only unpaid bills may be paid or voided' USING ERRCODE='23514';
        END IF;
        IF NEW.status='PAID' AND NOT EXISTS (
            SELECT 1 FROM public.users WHERE id=NEW.paid_by AND clinic_id=NEW.clinic_id
                AND active=true AND role IN ('OWNER','RECEPTION')
        ) THEN
            RAISE EXCEPTION 'Payment requires authorized clinic staff' USING ERRCODE='23514';
        END IF;
        IF NEW.status='VOID' AND NOT EXISTS (
            SELECT 1 FROM public.users WHERE id=NEW.voided_by AND clinic_id=NEW.clinic_id AND active=true AND role='OWNER'
        ) THEN
            RAISE EXCEPTION 'Only an active clinic owner can void an unpaid bill' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END; $$;
CREATE TRIGGER clinicflow_bill_guard BEFORE INSERT OR UPDATE OR DELETE ON public.bills
FOR EACH ROW EXECUTE FUNCTION public.guard_bill();

CREATE FUNCTION public.guard_bill_item() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP<>'INSERT' THEN
        RAISE EXCEPTION 'Bill line items are immutable' USING ERRCODE='23514';
    END IF;
    -- Serialize with payment and void transactions, even for direct database inserts.
    IF NOT EXISTS (SELECT 1 FROM public.bills WHERE id=NEW.bill_id AND status='UNPAID' FOR UPDATE) THEN
        RAISE EXCEPTION 'Bill items can be inserted only into an unpaid bill' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END; $$;
CREATE TRIGGER clinicflow_bill_items_guard BEFORE INSERT OR UPDATE OR DELETE ON public.bill_items
FOR EACH ROW EXECUTE FUNCTION public.guard_bill_item();

-- Check the sum at commit, after the header and all lines have been inserted.
CREATE FUNCTION public.verify_bill_totals() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE bid bigint; expected bigint; actual bigint; n integer; highest integer; first_position integer;
BEGIN
    IF TG_TABLE_NAME='bills' THEN bid:=NEW.id; ELSE bid:=NEW.bill_id; END IF;
    SELECT subtotal_paise INTO expected FROM public.bills WHERE id=bid;
    SELECT COALESCE(sum(line_total_paise),0),count(*),max(position),min(position)
        INTO actual,n,highest,first_position FROM public.bill_items WHERE bill_id=bid;
    IF n<1 OR highest<>n OR first_position<>1 OR actual<>expected THEN
        RAISE EXCEPTION 'Bill items must be contiguous and match the subtotal' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END; $$;
CREATE CONSTRAINT TRIGGER clinicflow_bill_totals
AFTER INSERT OR UPDATE ON public.bills DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION public.verify_bill_totals();
CREATE CONSTRAINT TRIGGER clinicflow_bill_item_totals
AFTER INSERT ON public.bill_items DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION public.verify_bill_totals();
COMMIT;
