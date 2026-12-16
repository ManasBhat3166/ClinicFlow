package com.clinic.reporting;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.security.AuthenticatedUser;

class ReportServiceTest {
    private static final LocalDate DAY=LocalDate.of(2026,12,16);

    @Test void unauthenticatedRejectedBeforeDatabase() {
        var jdbc=mock(JdbcTemplate.class);
        var ex=assertThrows(ResponseStatusException.class,()->new ReportService(jdbc).report(null,DAY,DAY));
        assertEquals(HttpStatus.FORBIDDEN,ex.getStatusCode());verifyNoInteractions(jdbc);
    }

    @Test void doctorAndReceptionistDeniedBeforeDatabase() {
        var jdbc=mock(JdbcTemplate.class);
        for(String role:new String[]{"DOCTOR","RECEPTION"}) {
            var user=new AuthenticatedUser(1L,2L,"0000000000",role);
            var ex=assertThrows(ResponseStatusException.class,()->new ReportService(jdbc).report(user,DAY,DAY));
            assertEquals(HttpStatus.FORBIDDEN,ex.getStatusCode());
        }
        verifyNoInteractions(jdbc);
    }

    @Test void inactiveOrWrongClinicOwnerDenied() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(1L),eq(2L))).thenReturn(false);
        var ex=assertThrows(ResponseStatusException.class,()->new ReportService(jdbc).report(
            new AuthenticatedUser(1L,2L,"0000000000","OWNER"),DAY,DAY));
        assertEquals(HttpStatus.FORBIDDEN,ex.getStatusCode());
        verify(jdbc).queryForObject(contains("active=true"),eq(Boolean.class),eq(1L),eq(2L));
        verifyNoMoreInteractions(jdbc);
    }

    @Test void inclusiveSingleDayAnd366DaysAccepted() {
        assertDoesNotThrow(()->ReportService.validateRange(DAY,DAY));
        assertDoesNotThrow(()->ReportService.validateRange(DAY,DAY.plusDays(365)));
    }

    @Test void reversedMissingOrOversizedRangeRejected() {
        assertEquals(HttpStatus.BAD_REQUEST,assertThrows(ResponseStatusException.class,()->ReportService.validateRange(DAY,DAY.minusDays(1))).getStatusCode());
        assertThrows(ResponseStatusException.class,()->ReportService.validateRange(null,DAY));
        assertThrows(ResponseStatusException.class,()->ReportService.validateRange(DAY,DAY.plusDays(366)));
    }

    @Test void extremeCalendarRejected() {
        assertThrows(ResponseStatusException.class,()->ReportService.validateRange(LocalDate.MIN,LocalDate.MIN));
        assertThrows(ResponseStatusException.class,()->ReportService.validateRange(LocalDate.MAX,LocalDate.MAX));
    }
}
