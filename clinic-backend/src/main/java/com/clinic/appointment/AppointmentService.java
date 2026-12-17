package com.clinic.appointment;

import static com.clinic.appointment.AppointmentModels.*;
import static org.springframework.http.HttpStatus.*;

import java.time.*;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.entity.Token;
import com.clinic.security.AuthenticatedUser;
import com.clinic.service.TokenService;

@Service
public class AppointmentService {
    private final JdbcTemplate jdbc;
    private final TokenService tokenService;

    public AppointmentService(JdbcTemplate jdbc, TokenService tokenService) {
        this.jdbc = jdbc;
        this.tokenService = tokenService;
    }

    private static final String SELECT = """
        SELECT a.*,p.name AS patient_name,d.name AS doctor_name,
               t.token_number,t.status AS token_status
        FROM public.appointments a
        JOIN public.patients p ON p.id=a.patient_id AND p.clinic_id=a.clinic_id
        JOIN public.doctors d ON d.id=a.doctor_id AND d.clinic_id=a.clinic_id
        LEFT JOIN public.tokens t ON t.id=a.token_id AND t.clinic_id=a.clinic_id
        """;

    static String displayStatus(String state, String tokenStatus) {
        if (!"CHECKED_IN".equals(state) || tokenStatus == null) return state;
        return switch (tokenStatus) {
            case "COMPLETED","IN_PROGRESS","CANCELLED","NO_SHOW","SKIPPED" -> tokenStatus;
            default -> state;
        };
    }

    private final RowMapper<Appointment> row = (rs,n) -> new Appointment(
        rs.getLong("id"),rs.getLong("patient_id"),rs.getLong("doctor_id"),
        rs.getString("patient_name"),rs.getString("doctor_name"),
        rs.getObject("appointment_date", LocalDate.class),rs.getObject("appointment_time", LocalTime.class),
        displayStatus(rs.getString("status"),rs.getString("token_status")),rs.getString("reason"),
        rs.getInt("revision"),rs.getObject("token_id", Long.class),
        rs.getObject("token_number", Integer.class),rs.getString("token_status"));

    private static ResponseStatusException error(org.springframework.http.HttpStatus status, String message) {
        return new ResponseStatusException(status,message);
    }

    private void actor(AuthenticatedUser user, boolean write) {
        if (user==null || user.role()==null || !(List.of("OWNER","RECEPTION","DOCTOR").contains(user.role())) ||
            (write && "DOCTOR".equals(user.role()))) throw error(FORBIDDEN,"Appointment access denied.");
        Boolean active = jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM public.users
            WHERE id=? AND clinic_id=? AND role=? AND active=true)
            """, Boolean.class,user.userId(),user.clinicId(),user.role());
        if (!Boolean.TRUE.equals(active)) throw error(FORBIDDEN,"Your account is inactive or no longer authorized.");
    }

    private void doctor(long clinicId,long doctorId) {
        Boolean found=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.doctors
            WHERE id=? AND clinic_id=? AND active=true)
            """,Boolean.class,doctorId,clinicId);
        if (!Boolean.TRUE.equals(found)) throw error(BAD_REQUEST,"Select an active doctor from your clinic.");
    }

    private void patient(long clinicId,long patientId) {
        Boolean found=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM public.patients WHERE id=? AND clinic_id=?)",
                Boolean.class,patientId,clinicId);
        if (!Boolean.TRUE.equals(found)) throw error(BAD_REQUEST,"Select a patient from your clinic.");
    }

    record Hours(LocalTime start, LocalTime end, boolean defaults) {}
    private Hours hours(long clinicId) {
        return jdbc.query("SELECT opd_start,opd_end FROM public.clinic_settings WHERE clinic_id=?",
            (rs,n) -> new Hours(rs.getObject(1,LocalTime.class),rs.getObject(2,LocalTime.class),false),clinicId)
            .stream().findFirst()
            .filter(h -> h.start()!=null && h.end()!=null)
            .orElse(new Hours(LocalTime.of(9,0),LocalTime.of(18,0),true));
    }

    static List<LocalTime> slotsFor(LocalDate day, Hours hours, LocalDateTime now) {
        if (day.isBefore(now.toLocalDate()) || day.isAfter(now.toLocalDate().plusYears(1))) return List.of();
        if (!hours.start().isBefore(hours.end())) throw error(BAD_REQUEST,"Configure daytime OPD hours in Clinic Settings.");
        List<LocalTime> result=new ArrayList<>();
        for (int minute=0;minute<=24*60-15;minute+=15) {
            LocalTime start=LocalTime.of(minute/60,minute%60);
            if (start.isBefore(hours.start()) || minute+15>hours.end().toSecondOfDay()/60 ||
                    day.atTime(start).isBefore(now)) continue;
            result.add(start);
        }
        return result;
    }

    static void validateSlot(LocalDate day,LocalTime time,Hours hours,LocalDateTime now) {
        if (day==null || time==null || !slotsFor(day,hours,now).contains(time))
            throw error(BAD_REQUEST,"Select a future 15-minute slot within OPD hours (up to one year ahead).");
    }

    @Transactional(readOnly=true)
    public List<Appointment> list(AuthenticatedUser user,LocalDate date,Long doctorId) {
        actor(user,false);
        String query=SELECT+" WHERE a.clinic_id=? AND a.appointment_date=?";
        List<Object> args=new ArrayList<>(List.of(user.clinicId(),date));
        if ("DOCTOR".equals(user.role())) {
            query+=" AND d.user_id=? AND d.active=true";
            args.add(user.userId());
        }
        if (doctorId!=null) { query+=" AND a.doctor_id=?"; args.add(doctorId); }
        return jdbc.query(query+" ORDER BY a.appointment_time,a.id",row,args.toArray());
    }

    @Transactional(readOnly=true)
    public Slots slots(AuthenticatedUser user,long doctorId,LocalDate date) {
        actor(user,true);
        doctor(user.clinicId(),doctorId);
        Hours h=hours(user.clinicId());
        Set<LocalTime> occupied=new HashSet<>(jdbc.query("""
            SELECT appointment_time FROM public.appointments
            WHERE clinic_id=? AND doctor_id=? AND appointment_date=? AND status IN ('BOOKED','CHECKED_IN')
            """,(rs,n)->rs.getObject(1,LocalTime.class),user.clinicId(),doctorId,date));
        List<LocalTime> slots=slotsFor(date,h,LocalDateTime.now()).stream().filter(t->!occupied.contains(t)).toList();
        return new Slots(date,h.start(),h.end(),h.defaults(),slots);
    }

    private Appointment read(long clinicId,long id,boolean lock) {
        return jdbc.query(SELECT+" WHERE a.clinic_id=? AND a.id=?"+(lock?" FOR UPDATE OF a":""),row,clinicId,id)
            .stream().findFirst().orElseThrow(()->error(NOT_FOUND,"Appointment not found."));
    }

    private Appointment booked(AuthenticatedUser user,long id,int revision) {
        actor(user,true);
        Appointment appointment=read(user.clinicId(),id,true);
        if (appointment.revision()!=revision || !"BOOKED".equals(appointment.status()))
            throw error(CONFLICT,"Appointment changed or is no longer booked. Refresh and try again.");
        return appointment;
    }

    private String reason(String reason) { return reason==null?"":reason.strip(); }
    private ResponseStatusException taken() {
        return error(CONFLICT,"That slot is already booked for the doctor or patient. Refresh and select another time.");
    }

    @Transactional
    public Appointment book(AuthenticatedUser user,Booking booking) {
        actor(user,true);
        doctor(user.clinicId(),booking.doctorId());
        patient(user.clinicId(),booking.patientId());
        validateSlot(booking.date(),booking.time(),hours(user.clinicId()),LocalDateTime.now());
        try {
            Long id=jdbc.queryForObject("""
                INSERT INTO public.appointments(clinic_id,doctor_id,patient_id,appointment_date,appointment_time,reason,created_by)
                VALUES(?,?,?,?,?,?,?) RETURNING id
                """,Long.class,user.clinicId(),booking.doctorId(),booking.patientId(),booking.date(),booking.time(),
                    reason(booking.reason()),user.userId());
            return read(user.clinicId(),Objects.requireNonNull(id),false);
        } catch(DuplicateKeyException ex) { throw taken(); }
    }

    @Transactional
    public Appointment reschedule(AuthenticatedUser user,long id,Reschedule request) {
        Appointment appointment=booked(user,id,request.revision());
        doctor(user.clinicId(),appointment.doctorId());
        validateSlot(request.date(),request.time(),hours(user.clinicId()),LocalDateTime.now());
        try {
            jdbc.update("""
                UPDATE public.appointments SET appointment_date=?,appointment_time=?,reason=?,revision=revision+1,updated_at=now()
                WHERE clinic_id=? AND id=?
                """,request.date(),request.time(),reason(request.reason()),user.clinicId(),id);
            return read(user.clinicId(),id,false);
        } catch(DuplicateKeyException ex) { throw taken(); }
    }

    @Transactional
    public Appointment cancel(AuthenticatedUser user,long id,int revision,boolean noShow) {
        Appointment appt=booked(user,id,revision);
        if (noShow && !LocalDateTime.now().isAfter(appt.date().atTime(appt.time())))
            throw error(BAD_REQUEST,"The scheduled time must pass before marking a no-show.");
        jdbc.update("""
            UPDATE public.appointments SET status=?,revision=revision+1,updated_at=now() WHERE clinic_id=? AND id=?
            """,noShow?"NO_SHOW":"CANCELLED",user.clinicId(),id);
        return read(user.clinicId(),id,false);
    }

    @Transactional
    public Appointment checkIn(AuthenticatedUser user,long id,int revision) {
        Appointment appt=booked(user,id,revision);
        if (!LocalDate.now().equals(appt.date())) throw error(BAD_REQUEST,"Check-in is available on the appointment date only.");
        doctor(user.clinicId(),appt.doctorId());
        // TokenService uses the existing doctor row lock and queue numbering.
        // Both writes share one transaction, so a failed link rolls back the token.
        Token token=tokenService.generateAppointmentToken(user.clinicId(),appt.patientId(),appt.doctorId());
        jdbc.update("""
            UPDATE public.appointments SET status='CHECKED_IN',token_id=?,revision=revision+1,updated_at=now()
            WHERE clinic_id=? AND id=?
            """,token.getId(),user.clinicId(),id);
        return read(user.clinicId(),id,false);
    }
}
