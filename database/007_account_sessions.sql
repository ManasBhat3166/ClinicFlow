-- Phase 8, apply once after 006_billing.sql. Test on a disposable DB first.
-- Existing staff credentials and all clinical data are retained.
BEGIN;
ALTER TABLE public.users ADD COLUMN session_version bigint NOT NULL DEFAULT 0 CHECK (session_version>=0);
CREATE FUNCTION public.bump_user_session_version() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.session_version IS DISTINCT FROM OLD.session_version THEN
        RAISE EXCEPTION 'Session version is managed by the account trigger' USING ERRCODE='23514';
    END IF;
    IF ROW(NEW.password_hash,NEW.active,NEW.role,NEW.clinic_id,NEW.mobile)
        IS DISTINCT FROM ROW(OLD.password_hash,OLD.active,OLD.role,OLD.clinic_id,OLD.mobile) THEN
        NEW.session_version:=OLD.session_version+1;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER clinicflow_user_session_version
BEFORE UPDATE ON public.users
FOR EACH ROW EXECUTE FUNCTION public.bump_user_session_version();
CREATE TABLE public.staff_account_events (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    clinic_id bigint NOT NULL REFERENCES public.clinics(id),
    actor_id bigint NOT NULL REFERENCES public.users(id),
    target_id bigint NOT NULL REFERENCES public.users(id),
    action varchar(24) NOT NULL CHECK(action IN ('CREATED','ACTIVATED','DEACTIVATED','PASSWORD_RESET','PASSWORD_CHANGED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_staff_account_events_clinic ON public.staff_account_events(clinic_id,id DESC);
CREATE FUNCTION public.guard_staff_account_event() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP<>'INSERT' THEN
        RAISE EXCEPTION 'Account event history is append-only' USING ERRCODE='23514';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM public.users WHERE id=NEW.actor_id AND clinic_id=NEW.clinic_id AND active=true AND role='OWNER')
        OR NOT EXISTS (SELECT 1 FROM public.users WHERE id=NEW.target_id AND clinic_id=NEW.clinic_id) THEN
        RAISE EXCEPTION 'Account event requires same-clinic authorized owner and target' USING ERRCODE='23514';
    END IF;
    IF NEW.action='PASSWORD_CHANGED' AND NEW.target_id<>NEW.actor_id THEN
        RAISE EXCEPTION 'Own password change must reference the owner' USING ERRCODE='23514';
    ELSIF NEW.action IN ('CREATED','ACTIVATED','DEACTIVATED') AND NOT EXISTS
        (SELECT 1 FROM public.users WHERE id=NEW.target_id AND role='RECEPTION') THEN
        RAISE EXCEPTION 'Receptionist account required' USING ERRCODE='23514';
    ELSIF NEW.action='PASSWORD_RESET' AND NOT EXISTS
        (SELECT 1 FROM public.users WHERE id=NEW.target_id AND role IN ('RECEPTION','DOCTOR')) THEN
        RAISE EXCEPTION 'Staff account required' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER clinicflow_staff_event_guard BEFORE INSERT OR UPDATE OR DELETE ON public.staff_account_events
FOR EACH ROW EXECUTE FUNCTION public.guard_staff_account_event();
COMMIT;
