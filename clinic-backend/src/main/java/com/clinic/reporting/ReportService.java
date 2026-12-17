package com.clinic.reporting;

import static com.clinic.reporting.ReportModels.*;
import static org.springframework.http.HttpStatus.*;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.security.AuthenticatedUser;

@Service
public class ReportService {
    private final JdbcTemplate jdbc;

    public ReportService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    static void validateRange(LocalDate from,LocalDate to) {
        if (from==null || to==null || from.isAfter(to) || from.getYear()<1900 || to.getYear()>9998 ||
            ChronoUnit.DAYS.between(from,to)>=366)
            throw new ResponseStatusException(BAD_REQUEST,"Select a valid date range of at most 366 days.");
    }

    private void owner(AuthenticatedUser user) {
        if (user==null || user.userId()==null || user.clinicId()==null || !"OWNER".equals(user.role()))
            throw new ResponseStatusException(FORBIDDEN,"Only the clinic owner can access reports.");
        Boolean active=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.users WHERE id=? AND clinic_id=? AND role='OWNER' AND active=true)
            """,Boolean.class,user.userId(),user.clinicId());
        if (!Boolean.TRUE.equals(active))
            throw new ResponseStatusException(FORBIDDEN,"Your owner account is not active or authorized.");
    }

    // All measures come from a single database statement/snapshot.
    @Transactional(readOnly=true)
    public Report report(AuthenticatedUser user,LocalDate from,LocalDate to) {
        owner(user);
        validateRange(from,to);
        return jdbc.query(ReportQueries.REPORT,rs->{
            Summary summary=null;
            List<Day> days=new ArrayList<>();
            List<Doctor> doctors=new ArrayList<>();
            List<AppointmentStatus> appointments=new ArrayList<>();
            List<PaymentMethod> payments=new ArrayList<>();
            while(rs.next()) {
                switch(rs.getInt("kind")) {
                    case 0 -> summary=new Summary(rs.getLong("patients"),rs.getLong("tokens"),
                        rs.getLong("consultations"),rs.getLong("appointments"),rs.getLong("paid_bills"),
                        rs.getLong("collected_paise"),rs.getLong("issued_bills"),rs.getLong("issued_paise"),
                        rs.getLong("unpaid_issued_bills"),rs.getLong("unpaid_issued_paise"),
                        rs.getLong("outstanding_bills"),rs.getLong("outstanding_paise"));
                    case 1 -> days.add(new Day(rs.getObject("day",LocalDate.class),rs.getLong("patients"),
                        rs.getLong("tokens"),rs.getLong("consultations"),rs.getLong("appointments"),
                        rs.getLong("paid_bills"),rs.getLong("collected_paise")));
                    case 2 -> doctors.add(new Doctor(rs.getLong("doctor_id"),rs.getString("label"),rs.getBoolean("active"),
                        rs.getLong("tokens"),rs.getLong("consultations"),rs.getLong("appointments"),
                        rs.getLong("paid_bills"),rs.getLong("collected_paise")));
                    case 3 -> appointments.add(new AppointmentStatus(rs.getString("label"),rs.getLong("category_count")));
                    case 4 -> payments.add(new PaymentMethod(rs.getString("label"),rs.getLong("category_count"),
                        rs.getLong("collected_paise")));
                    default -> throw new IllegalStateException("Unexpected report result");
                }
            }
            return new Report(from,to,Objects.requireNonNull(summary),days,doctors,appointments,payments);
        },user.clinicId(),from,to);
    }
}
