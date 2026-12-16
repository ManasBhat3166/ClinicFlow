package com.clinic.billing;

import static com.clinic.billing.BillingModels.*;
import static org.springframework.http.HttpStatus.*;

import java.time.LocalDate;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.security.AuthenticatedUser;

@Service
public class BillingService {
    private final JdbcTemplate jdbc;
    public BillingService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    private static final RowMapper<Item> ITEM=(rs,n)->new Item(rs.getInt("position"),rs.getString("description"),
        rs.getInt("quantity"),rs.getLong("unit_paise"),rs.getLong("line_total_paise"));

    private static final RowMapper<Bill> BILL=(rs,n)->new Bill(
        rs.getLong("id"),rs.getLong("visit_id"),rs.getLong("patient_id"),rs.getString("patient_name"),
        rs.getString("doctor_name"),rs.getString("clinic_name"),rs.getString("clinic_address"),rs.getString("clinic_phone"),
        rs.getObject("consultation_date",LocalDate.class),rs.getObject("issued_date",LocalDate.class),rs.getString("created_at"),
        rs.getLong("subtotal_paise"),rs.getLong("discount_paise"),rs.getLong("total_paise"),rs.getString("status"),
        rs.getInt("revision"),rs.getString("payment_method"),rs.getString("payment_reference"),rs.getString("paid_at"),
        rs.getString("void_reason"),rs.getString("voided_at"),List.of());

    private record VisitContext(long clinicId,long visitId,long patientId,long doctorId,String clinicName,String clinicAddress,
        String clinicPhone,String patientName,String doctorName,LocalDate date) {}

    private static ResponseStatusException error(org.springframework.http.HttpStatus status,String message) {
        return new ResponseStatusException(status,message);
    }

    private void staff(AuthenticatedUser user,boolean ownerOnly) {
        if(user==null || user.role()==null || !List.of("OWNER","RECEPTION").contains(user.role()) ||
            (ownerOnly && !"OWNER".equals(user.role())))
            throw error(FORBIDDEN,"Billing access denied.");
        Boolean active=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.users WHERE id=? AND clinic_id=? AND role=? AND active=true)
            """,Boolean.class,user.userId(),user.clinicId(),user.role());
        if(!Boolean.TRUE.equals(active)) throw error(FORBIDDEN,"Your account is inactive or no longer authorized.");
    }

    @Transactional(readOnly=true)
    public Workspace workspace(AuthenticatedUser user,LocalDate date,Long patientId) {
        staff(user,false);
        if(patientId!=null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM public.patients WHERE id=? AND clinic_id=?)",
                Boolean.class,patientId,user.clinicId())))
            throw error(NOT_FOUND,"Patient not found in this clinic.");

        String readyQuery="""
            SELECT v.id,v.patient_id,p.name AS patient_name,d.name AS doctor_name,t.token_number,
                   v.completed_at::date AS consultation_date,v.completed_at
            FROM public.visits v
            JOIN public.patients p ON p.id=v.patient_id AND p.clinic_id=v.clinic_id
            JOIN public.doctors d ON d.id=v.doctor_id AND d.clinic_id=v.clinic_id
            JOIN public.tokens t ON t.id=v.token_id AND t.clinic_id=v.clinic_id
                AND t.doctor_id=v.doctor_id AND t.patient_id=v.patient_id
            WHERE v.clinic_id=? AND v.completed_at IS NOT NULL AND t.status='COMPLETED'
                AND NOT EXISTS (SELECT 1 FROM public.bills b WHERE b.visit_id=v.id AND b.status<>'VOID')
            """;
        Object selection=patientId==null?date:patientId;
        List<PendingVisit> ready=jdbc.query(readyQuery+(patientId==null?
                " AND v.completed_at::date=?":" AND v.patient_id=?")+" ORDER BY v.completed_at DESC,v.id DESC",
            (rs,n)->new PendingVisit(rs.getLong("id"),rs.getLong("patient_id"),rs.getString("patient_name"),
                rs.getString("doctor_name"),rs.getInt("token_number"),rs.getObject("consultation_date",LocalDate.class),
                rs.getString("completed_at")),user.clinicId(),selection);
        List<Bill> bills=jdbc.query("SELECT * FROM public.bills WHERE clinic_id=? AND "+
            (patientId==null?"issued_date=?":"patient_id=?")+" ORDER BY id DESC",BILL,user.clinicId(),selection);
        return new Workspace(ready,bills);
    }

    private VisitContext completedVisit(long clinicId,long visitId) {
        return jdbc.query("""
            SELECT v.id,v.clinic_id,v.patient_id,v.doctor_id,v.completed_at::date AS day,
                   c.name AS clinic_name,c.address,c.phone,p.name AS patient_name,d.name AS doctor_name
            FROM public.visits v
            JOIN public.tokens t ON t.id=v.token_id AND t.clinic_id=v.clinic_id
                AND t.doctor_id=v.doctor_id AND t.patient_id=v.patient_id
            JOIN public.clinics c ON c.id=v.clinic_id
            JOIN public.patients p ON p.id=v.patient_id AND p.clinic_id=v.clinic_id
            JOIN public.doctors d ON d.id=v.doctor_id AND d.clinic_id=v.clinic_id
            WHERE v.clinic_id=? AND v.id=? AND v.completed_at IS NOT NULL AND t.status='COMPLETED'
            FOR UPDATE OF v
            """,(rs,n)->new VisitContext(rs.getLong("clinic_id"),rs.getLong("id"),
                rs.getLong("patient_id"),rs.getLong("doctor_id"),rs.getString("clinic_name"),rs.getString("address"),
                rs.getString("phone"),rs.getString("patient_name"),rs.getString("doctor_name"),
                rs.getObject("day",LocalDate.class)),clinicId,visitId)
            .stream().findFirst().orElseThrow(()->error(NOT_FOUND,"Completed consultation not found."));
    }

    private Bill header(long clinicId,long id,boolean lock) {
        return jdbc.query("SELECT * FROM public.bills WHERE clinic_id=? AND id=?"+(lock?" FOR UPDATE":""),
            BILL,clinicId,id).stream().findFirst().orElseThrow(()->error(NOT_FOUND,"Bill not found."));
    }
    private Bill details(long clinicId,long id) {
        Bill b=header(clinicId,id,false);
        List<Item> items=jdbc.query("SELECT * FROM public.bill_items WHERE bill_id=? ORDER BY position",ITEM,b.id());
        return new Bill(b.id(),b.visitId(),b.patientId(),b.patientName(),b.doctorName(),b.clinicName(),b.clinicAddress(),
            b.clinicPhone(),b.consultationDate(),b.issuedDate(),b.createdAt(),b.subtotalPaise(),b.discountPaise(),b.totalPaise(),
            b.status(),b.revision(),b.paymentMethod(),b.paymentReference(),b.paidAt(),b.voidReason(),b.voidedAt(),items);
    }
    @Transactional(readOnly=true)
    public Bill get(AuthenticatedUser user,long id) {
        staff(user,false);
        return details(user.clinicId(),id);
    }

    @Transactional
    public Bill create(AuthenticatedUser user,CreateBill input) {
        staff(user,false);
        Amounts amounts;
        try { amounts=BillingAmounts.calculate(input); }
        catch (IllegalArgumentException | ArithmeticException e) { throw error(BAD_REQUEST,e.getMessage()); }
        VisitContext v=completedVisit(user.clinicId(),input.visitId());
        if(Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM public.bills WHERE visit_id=? AND status<>'VOID')",
            Boolean.class,v.visitId()))) throw error(CONFLICT,"A bill already exists for this consultation.");
        try {
            Long id=jdbc.queryForObject("""
                INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,clinic_address,clinic_phone,
                   patient_name,doctor_name,consultation_date,subtotal_paise,discount_paise,created_by)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id
                """,Long.class,v.clinicId(),v.visitId(),v.patientId(),v.doctorId(),v.clinicName(),v.clinicAddress(),
                v.clinicPhone(),v.patientName(),v.doctorName(),v.date(),amounts.subtotalPaise(),amounts.discountPaise(),user.userId());
            for(Item i:amounts.items()) jdbc.update("""
                INSERT INTO public.bill_items(bill_id,position,description,quantity,unit_paise) VALUES(?,?,?,?,?)
                """,id,i.position(),i.description(),i.quantity(),i.unitPaise());
            return details(user.clinicId(),Objects.requireNonNull(id));
        } catch(DuplicateKeyException ex) {
            throw error(CONFLICT,"A bill already exists for this consultation. Refresh billing.");
        }
    }

    private Bill unpaid(long clinicId,long id,int revision) {
        Bill b=header(clinicId,id,true);
        if(!"UNPAID".equals(b.status()) || b.revision()!=revision)
            throw error(CONFLICT,"Bill changed or is no longer unpaid. Refresh before continuing.");
        return b;
    }

    @Transactional
    public Bill pay(AuthenticatedUser user,long id,Payment payment) {
        staff(user,false);
        Bill bill=unpaid(user.clinicId(),id,payment.revision());
        if(!Objects.equals(payment.amountPaise(),bill.totalPaise()))
            throw error(BAD_REQUEST,"Recorded payment must equal the full outstanding amount.");
        if(payment.method()==null || !List.of("CASH","UPI","CARD").contains(payment.method()))
            throw error(BAD_REQUEST,"Choose Cash, UPI or Card.");
        String ref;
        try { ref=BillingAmounts.reference(payment.reference(),payment.method()); }
        catch (IllegalArgumentException ex) { throw error(BAD_REQUEST,ex.getMessage()); }
        jdbc.update("""
            UPDATE public.bills SET status='PAID',revision=revision+1,payment_method=?,payment_reference=?,
                paid_at=now(),paid_by=? WHERE clinic_id=? AND id=?
            """,payment.method(),ref,user.userId(),user.clinicId(),id);
        return details(user.clinicId(),id);
    }

    @Transactional
    public Bill voidBill(AuthenticatedUser user,long id,VoidBill input) {
        staff(user,true);
        unpaid(user.clinicId(),id,input.revision());
        String reason=input.reason()==null?"":input.reason().strip();
        if(reason.isBlank() || reason.length()>200) throw error(BAD_REQUEST,"Enter a reason for voiding this unpaid bill.");
        jdbc.update("""
            UPDATE public.bills SET status='VOID',revision=revision+1,void_reason=?,voided_at=now(),voided_by=?
            WHERE clinic_id=? AND id=?
            """,reason,user.userId(),user.clinicId(),id);
        return details(user.clinicId(),id);
    }
}
