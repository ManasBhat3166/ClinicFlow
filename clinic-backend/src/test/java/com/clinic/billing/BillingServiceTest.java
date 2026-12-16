package com.clinic.billing;

import static com.clinic.billing.BillingModels.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.security.AuthenticatedUser;

class BillingServiceTest {
    @Test void doctorCannotCreateBill() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        var service=new BillingService(jdbc);
        var doctor=new AuthenticatedUser(1L,2L,"0000000000","DOCTOR");
        var ex=assertThrows(ResponseStatusException.class,()->service.create(doctor,new CreateBill(1L,100L,List.of(),0L)));
        assertEquals(HttpStatus.FORBIDDEN,ex.getStatusCode());verifyNoInteractions(jdbc);
    }
    @Test void receptionistCannotVoidBill() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        var service=new BillingService(jdbc);
        var reception=new AuthenticatedUser(1L,2L,"0000000000","RECEPTION");
        var ex=assertThrows(ResponseStatusException.class,()->service.voidBill(reception,1L,new VoidBill(1,"Correction")));
        assertEquals(HttpStatus.FORBIDDEN,ex.getStatusCode());verifyNoInteractions(jdbc);
    }
    @Test void unauthenticatedCannotReadWorkspace() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        var ex=assertThrows(ResponseStatusException.class,()->new BillingService(jdbc).workspace(null,LocalDate.now(),null));
        assertEquals(HttpStatus.FORBIDDEN,ex.getStatusCode());verifyNoInteractions(jdbc);
    }
}
