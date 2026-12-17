package com.clinic.prescription;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.*;
import com.clinic.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class PrescriptionServiceTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final PrescriptionService service=new PrescriptionService(jdbc);

    @Test void receptionistCannotReadClinicalData() {
        var user=new AuthenticatedUser(1L,1L,"test","RECEPTION");
        var error=assertThrows(ResponseStatusException.class,()->service.get(user,1));
        assertEquals(FORBIDDEN,error.getStatusCode());
        verifyNoInteractions(jdbc);
    }

    @Test void ownerCannotReadDoctorClinicalHistory() {
        var user=new AuthenticatedUser(2L,1L,"test","OWNER");
        var error=assertThrows(ResponseStatusException.class,()->service.history(user,1));
        assertEquals(FORBIDDEN,error.getStatusCode());
        verifyNoInteractions(jdbc);
    }

    @Test void inaccessibleVisitReturnsNotFound() {
        var user=new AuthenticatedUser(5L,2L,"test","DOCTOR");
        var error=assertThrows(ResponseStatusException.class,()->service.get(user,99));
        assertEquals(NOT_FOUND,error.getStatusCode());
    }
    @Test void draftBlocksCompletion() {
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(3L))).thenReturn(true);
        var error=assertThrows(ResponseStatusException.class,()->service.ensureReadyToComplete(3));
        assertEquals(CONFLICT,error.getStatusCode());
    }
    @Test void noDraftAllowsCompletion() {
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(3L))).thenReturn(false);
        assertDoesNotThrow(()->service.ensureReadyToComplete(3));
    }
}
