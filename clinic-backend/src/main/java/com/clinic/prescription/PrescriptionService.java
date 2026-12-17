package com.clinic.prescription;

import static com.clinic.prescription.PrescriptionModels.*;
import static org.springframework.http.HttpStatus.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.clinic.security.AuthenticatedUser;

@Service
public class PrescriptionService {
    private final JdbcTemplate jdbc;

    public PrescriptionService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private record VisitContext(long visitId, boolean completed, String tokenStatus,
        LocalDate visitDate, String clinicName, String clinicAddress, String clinicPhone,
        String doctorName, String doctorSpecialization, String patientName) {}

    // No tenant, patient or doctor ID supplied in the request body is trusted.
    private void doctor(AuthenticatedUser user) {
        if (user == null || !"DOCTOR".equals(user.role()))
            throw new ResponseStatusException(FORBIDDEN, "Doctor access required.");
    }

    private VisitContext visit(AuthenticatedUser user, long visitId, boolean lock) {
        doctor(user);
        // Serialize writes with Phase 3's existing pessimistic doctor lock.
        if (lock) {
            List<Long> locked = jdbc.query("""
                SELECT d.id FROM public.visits v
                JOIN public.doctors d ON d.id=v.doctor_id AND d.clinic_id=v.clinic_id
                JOIN public.users u ON u.id=d.user_id AND u.clinic_id=d.clinic_id
                WHERE v.id=? AND v.clinic_id=? AND u.id=? AND u.active=true
                    AND u.role='DOCTOR' AND d.active=true
                FOR UPDATE OF d
                """, (rs, n) -> rs.getLong(1), visitId, user.clinicId(), user.userId());
            if (locked.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Visit not found.");
        }
        // Separate statement after acquiring the lock: refresh the visit and token state.
        return jdbc.query("""
            SELECT v.id,v.completed_at,t.status AS token_status,v.visit_date::date AS day,
                   c.name AS clinic_name,c.address,c.phone,d.name AS doctor_name,
                   d.specialization,p.name AS patient_name
            FROM public.visits v
            JOIN public.doctors d ON d.id=v.doctor_id AND d.clinic_id=v.clinic_id
            JOIN public.users u ON u.id=d.user_id AND u.clinic_id=v.clinic_id
            JOIN public.patients p ON p.id=v.patient_id AND p.clinic_id=v.clinic_id
            JOIN public.clinics c ON c.id=v.clinic_id
            JOIN public.tokens t ON t.id=v.token_id AND t.clinic_id=v.clinic_id
                AND t.doctor_id=v.doctor_id AND t.patient_id=v.patient_id
            WHERE v.id=? AND v.clinic_id=? AND u.id=? AND u.active=true
                AND u.role='DOCTOR'
            """, (rs,n) -> new VisitContext(rs.getLong("id"),
                rs.getObject("completed_at") != null, rs.getString("token_status"),
                rs.getObject("day",LocalDate.class),rs.getString("clinic_name"),
                rs.getString("address"),rs.getString("phone"),rs.getString("doctor_name"),
                rs.getString("specialization"),rs.getString("patient_name")),
            visitId,user.clinicId(),user.userId()).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"Visit not found."));
    }

    private Optional<Prescription> read(long visitId) {
        return jdbc.query("""
            SELECT * FROM public.prescriptions WHERE visit_id=?
            """, (rs,n) -> new Prescription(rs.getLong("id"),rs.getLong("visit_id"),
                rs.getString("status"),rs.getInt("revision"),rs.getObject("follow_up_date",LocalDate.class),
                rs.getString("general_instructions"),rs.getString("issued_at"),
                rs.getString("clinic_name"),rs.getString("clinic_address"),rs.getString("clinic_phone"),
                rs.getString("doctor_name"),rs.getString("doctor_specialization"),
                rs.getString("patient_name"),List.of()),visitId).stream().findFirst().map(p -> {
            List<Medicine> medicines = jdbc.query("""
                SELECT medicine_name,dosage,frequency,route,duration,instructions
                FROM public.prescription_items WHERE prescription_id=? ORDER BY position
                """,(rs,n) -> new Medicine(rs.getString(1),rs.getString(2),rs.getString(3),
                    rs.getString(4),rs.getString(5),rs.getString(6)),p.id());
            return new Prescription(p.id(),p.visitId(),p.status(),p.revision(),p.followUpDate(),
                p.generalInstructions(),p.issuedAt(),p.clinicName(),p.clinicAddress(),
                p.clinicPhone(),p.doctorName(),p.doctorSpecialization(),p.patientName(),medicines);
        });
    }

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Optional<Prescription> get(AuthenticatedUser user, long visitId) {
        visit(user,visitId,false);
        return read(visitId);
    }

    private void active(VisitContext v) {
        if (v.completed() || !"IN_PROGRESS".equals(v.tokenStatus()))
            throw new ResponseStatusException(CONFLICT,"This consultation is not active.");
    }

    private void revision(Prescription existing,int expected) {
        if (existing != null && "FINALIZED".equals(existing.status()))
            throw new ResponseStatusException(CONFLICT,"A finalized prescription cannot be edited.");
        if ((existing == null ? 0 : existing.revision()) != expected)
            throw new ResponseStatusException(CONFLICT,"Prescription changed. Reload before editing.");
    }

    @Transactional
    public Prescription save(AuthenticatedUser user,long visitId,Draft draft,boolean finalize) {
        VisitContext v = visit(user,visitId,true);
        active(v);
        if (draft.followUpDate() != null && draft.followUpDate().isBefore(v.visitDate()))
            throw new ResponseStatusException(BAD_REQUEST,"Follow-up cannot precede the visit date.");
        Prescription existing = read(visitId).orElse(null);
        revision(existing,draft.revision());
        long id;
        if (existing == null) {
            id = jdbc.queryForObject("""
                INSERT INTO public.prescriptions (visit_id,follow_up_date,general_instructions)
                VALUES (?,?,?) RETURNING id
                """,Long.class,visitId,draft.followUpDate(),draft.generalInstructions().trim());
        } else {
            id = existing.id();
            jdbc.update("""
                UPDATE public.prescriptions SET follow_up_date=?,general_instructions=?,
                    revision=nextval('public.prescription_revision_seq'),updated_at=now() WHERE id=?
                """,draft.followUpDate(),draft.generalInstructions().trim(),id);
            jdbc.update("DELETE FROM public.prescription_items WHERE prescription_id=?",id);
        }
        int position=0;
        for (Medicine m : draft.medicines()) {
            jdbc.update("""
                INSERT INTO public.prescription_items
                (prescription_id,position,medicine_name,dosage,frequency,route,duration,instructions)
                VALUES (?,?,?,?,?,?,?,?)
                """,id,++position,m.medicineName().trim(),m.dosage().trim(),
                m.frequency().trim(),m.route().trim(),m.duration().trim(),m.instructions().trim());
        }
        if (finalize) {
            jdbc.update("""
                UPDATE public.prescriptions SET status='FINALIZED',issued_at=now(),
                    clinic_name=?,clinic_address=?,clinic_phone=?,doctor_name=?,
                    doctor_specialization=?,patient_name=?,updated_at=now() WHERE id=?
                """,v.clinicName(),v.clinicAddress(),v.clinicPhone(),v.doctorName(),
                v.doctorSpecialization(),v.patientName(),id);
        }
        return read(visitId).orElseThrow();
    }

    @Transactional
    public void discard(AuthenticatedUser user,long visitId,int expected) {
        VisitContext v = visit(user,visitId,true);
        active(v);
        Prescription p = read(visitId).orElseThrow(() ->
            new ResponseStatusException(NOT_FOUND,"No prescription draft."));
        revision(p,expected);
        jdbc.update("DELETE FROM public.prescriptions WHERE id=?",p.id());
    }

    // Phase 3 calls this after acquiring its doctor lock; no independent transaction.
    public void ensureReadyToComplete(long visitId) {
        Boolean draft = jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM public.prescriptions WHERE visit_id=? AND status='DRAFT')
            """,Boolean.class,visitId);
        if (Boolean.TRUE.equals(draft))
            throw new ResponseStatusException(CONFLICT,"Finalize or discard the prescription draft first.");
    }

    @Transactional(readOnly=true)
    public List<History> history(AuthenticatedUser user,long patientId) {
        doctor(user);
        // This feature deliberately exposes only this doctor's completed records.
        return jdbc.query("""
            SELECT v.id,v.visit_date::date::text,v.completed_at::text,d.name AS doctor_name,
                n.symptoms,n.diagnosis,n.prescription,n.advice,r.status
            FROM public.visits v
            JOIN public.doctors d ON d.id=v.doctor_id AND d.clinic_id=v.clinic_id
            JOIN public.users u ON u.id=d.user_id AND u.clinic_id=v.clinic_id
            JOIN public.patients p ON p.id=v.patient_id AND p.clinic_id=v.clinic_id
            LEFT JOIN public.visit_notes n ON n.visit_id=v.id
            LEFT JOIN public.prescriptions r ON r.visit_id=v.id AND r.status='FINALIZED'
            WHERE v.clinic_id=? AND u.id=? AND u.active=true AND u.role='DOCTOR'
                AND v.patient_id=? AND v.completed_at IS NOT NULL
            ORDER BY v.visit_date DESC,v.id DESC LIMIT 100
            """,(rs,n) -> new History(rs.getLong(1),rs.getString(2),rs.getString(3),
                rs.getString(4),rs.getString(5),rs.getString(6),rs.getString(7),
                rs.getString(8),rs.getString(9)),user.clinicId(),user.userId(),patientId);
    }
}
