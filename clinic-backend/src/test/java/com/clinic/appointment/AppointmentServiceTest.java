package com.clinic.appointment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.appointment.AppointmentModels.Booking;
import com.clinic.security.AuthenticatedUser;
import com.clinic.service.TokenService;

class AppointmentServiceTest {
    private final LocalDate day=LocalDate.of(2027,1,12);
    private final LocalDateTime now=day.atTime(9,8);
    private final AppointmentService.Hours hours=new AppointmentService.Hours(LocalTime.of(9,0),LocalTime.of(10,0),false);

    @Test void slotsExcludePastAndFitOfficeHours() {
        assertEquals(List.of(LocalTime.of(9,15),LocalTime.of(9,30),LocalTime.of(9,45)),
            AppointmentService.slotsFor(day,hours,now));
    }
    @Test void slotGridAndEndBoundaryAreEnforced() {
        assertDoesNotThrow(()->AppointmentService.validateSlot(day,LocalTime.of(9,30),hours,now));
        assertThrows(ResponseStatusException.class,()->AppointmentService.validateSlot(day,LocalTime.of(9,31),hours,now));
        assertThrows(ResponseStatusException.class,()->AppointmentService.validateSlot(day,LocalTime.of(10,0),hours,now));
    }
    @Test void pastAndDistantDatesAreUnavailable() {
        assertTrue(AppointmentService.slotsFor(day.minusDays(1),hours,now).isEmpty());
        assertTrue(AppointmentService.slotsFor(day.plusYears(1).plusDays(1),hours,now).isEmpty());
    }
    @Test void partialQuarterHourIsNotOffered() {
        var shortHours=new AppointmentService.Hours(LocalTime.of(9,7),LocalTime.of(9,38),false);
        assertEquals(List.of(LocalTime.of(9,15)),AppointmentService.slotsFor(day,shortHours,now));
    }
    @Test void invalidHoursAreRejected() {
        var invalid=new AppointmentService.Hours(LocalTime.of(17,0),LocalTime.of(9,0),false);
        assertThrows(ResponseStatusException.class,()->AppointmentService.slotsFor(day,invalid,now));
    }
    @Test void tokenStatusDeterminesDisplayedStatus() {
        assertEquals("CHECKED_IN",AppointmentService.displayStatus("CHECKED_IN","WAITING"));
        assertEquals("CHECKED_IN",AppointmentService.displayStatus("CHECKED_IN","CALLED"));
        for (String status:List.of("IN_PROGRESS","COMPLETED","SKIPPED","CANCELLED","NO_SHOW"))
            assertEquals(status,AppointmentService.displayStatus("CHECKED_IN",status));
        assertEquals("BOOKED",AppointmentService.displayStatus("BOOKED",null));
    }
    @Test void doctorsCannotBook() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        TokenService tokens=mock(TokenService.class);
        AppointmentService service=new AppointmentService(jdbc,tokens);
        AuthenticatedUser doctor=new AuthenticatedUser(1L,2L,"0000000000","DOCTOR");
        var ex=assertThrows(ResponseStatusException.class,()->service.book(doctor,new Booking(1L,2L,day,LocalTime.of(9,30),"")));
        assertEquals(HttpStatus.FORBIDDEN,ex.getStatusCode());
        verifyNoInteractions(jdbc,tokens);
    }
    @Test void unauthenticatedUsersCannotList() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        TokenService tokens=mock(TokenService.class);
        var ex=assertThrows(ResponseStatusException.class,()->new AppointmentService(jdbc,tokens).list(null,day,null));
        assertEquals(HttpStatus.FORBIDDEN,ex.getStatusCode());
        verifyNoInteractions(jdbc,tokens);
    }
}
