package com.clinic.reporting;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.security.AuthenticatedUser;

/** Only run against the explicit, disposable local Phase 7 database.
 *  Exercises the actual JDBC mappings and SQL, with rolled-back synthetic records. */
@EnabledIfEnvironmentVariable(named="SPRING_DATASOURCE_URL",matches="jdbc:postgresql://localhost:5432/clinicflow_phase[789]_test")
class ReportDatabaseTest {
    @Test void exactReportsWithIsolatedClinicsAndDateBoundaries() throws Exception {
        try(var connection=DriverManager.getConnection(System.getenv("SPRING_DATASOURCE_URL"),
                System.getenv("SPRING_DATASOURCE_USERNAME"),System.getenv("SPRING_DATASOURCE_PASSWORD"))) {
            connection.setAutoCommit(false);
            try {
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
                assertTrue(java.util.Set.of("clinicflow_phase7_test","clinicflow_phase8_test","clinicflow_phase9_test").contains(jdbc.queryForObject("SELECT current_database()",String.class)));
                jdbc.execute("SET LOCAL TIME ZONE 'Asia/Kolkata'");
                try(var stream=Objects.requireNonNull(getClass().getResourceAsStream("/reporting/fixture.sql"))) {
                    jdbc.execute(new String(stream.readAllBytes(),StandardCharsets.UTF_8));
                }
                jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
                var ids=jdbc.queryForMap("SELECT * FROM report_fixture_ids");
                long clinic=((Number)ids.get("clinic")).longValue(), owner=((Number)ids.get("owner_id")).longValue();
                long other=((Number)ids.get("other_clinic")).longValue(), otherOwner=((Number)ids.get("other_owner")).longValue();
                var service=new ReportService(jdbc);
                var user=new AuthenticatedUser(owner,clinic,"0000000701","OWNER");
                var from=LocalDate.of(2026,12,14);
                var to=LocalDate.of(2026,12,16);
                var report=service.report(user,from,to);
                var s=report.summary();
                assertEquals(2,s.patients());assertEquals(4,s.tokens());assertEquals(3,s.consultations());
                assertEquals(6,s.appointments());assertEquals(2,s.paidBills());assertEquals(75001,s.collectedPaise());
                assertEquals(3,s.issuedBills());assertEquals(92001,s.issuedPaise());
                assertEquals(1,s.unpaidIssuedBills());assertEquals(12000,s.unpaidIssuedPaise());
                assertEquals(2,s.outstandingBills());assertEquals(27000,s.outstandingPaise());
                assertEquals(3,report.days().size());assertEquals(25000,report.days().get(0).collectedPaise());
                assertEquals(50001,report.days().get(1).collectedPaise());assertEquals(0,report.days().get(2).collectedPaise());
                assertEquals(2,report.days().get(0).tokens());assertEquals(1,report.days().get(0).patients());
                assertEquals(3,report.days().stream().mapToLong(ReportModels.Day::patients).sum());
                assertEquals(2,report.doctors().size());assertEquals("Doctor A",report.doctors().get(0).doctorName());
                assertEquals(2,report.doctors().get(0).consultations());assertEquals(75001,report.doctors().get(0).collectedPaise());
                assertFalse(report.doctors().get(1).active());assertEquals(1,report.doctors().get(1).consultations());
                assertEquals(2,report.appointmentStatuses().stream().filter(a->a.status().equals("COMPLETED")).findFirst().orElseThrow().count());
                assertEquals(1,report.appointmentStatuses().stream().filter(a->a.status().equals("CHECKED_IN")).findFirst().orElseThrow().count());
                assertEquals(6,report.appointmentStatuses().stream().mapToLong(ReportModels.AppointmentStatus::count).sum());
                assertEquals(25000,report.paymentMethods().get(0).collectedPaise());
                assertEquals(50001,report.paymentMethods().get(1).collectedPaise());
                assertEquals(0,report.paymentMethods().get(2).collectedPaise());
                var otherReport=service.report(new AuthenticatedUser(otherOwner,other,"0000000702","OWNER"),from,to);
                assertEquals(999999,otherReport.summary().collectedPaise());assertEquals(1,otherReport.summary().patients());
                assertThrows(ResponseStatusException.class,()->service.report(new AuthenticatedUser(owner,other,"0000000701","OWNER"),from,to));
                var empty=service.report(user,to.plusDays(4),to.plusDays(6));
                assertEquals(3,empty.days().size());assertEquals(0,empty.summary().collectedPaise());assertEquals(0,empty.summary().consultations());
                assertEquals(27000,empty.summary().outstandingPaise());assertTrue(empty.doctors().isEmpty());
                assertTrue(empty.days().stream().allMatch(d->d.patients()==0&&d.collectedPaise()==0));
            } finally { connection.rollback(); }
        }
    }
}
