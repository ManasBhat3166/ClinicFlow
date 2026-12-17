package com.clinic.staff;

import com.clinic.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import static com.clinic.staff.StaffModels.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StaffServiceTest {
    @Test void nonOwnersCannotManageStaff(){
        var jdbc=mock(JdbcTemplate.class);var service=new StaffService(jdbc);
        for(String role:new String[]{"RECEPTION","DOCTOR"}){
            var actor=new AuthenticatedUser(1L,2L,"0000000000",role);
            assertEquals(403,assertThrows(ResponseStatusException.class,()->service.directory(actor)).getStatusCode().value());
            assertEquals(403,assertThrows(ResponseStatusException.class,()->service.create(actor,new CreateReceptionist("Test","0000000001","synthetic-password","no"))).getStatusCode().value());
        }
        verifyNoInteractions(jdbc);
    }
    @Test void passwordPolicyEnforcesCodePointsAndBcryptByteLimit(){
        assertThrows(ResponseStatusException.class,()->StaffService.validateNewPassword("too-short"));
        assertThrows(ResponseStatusException.class,()->StaffService.validateNewPassword("é".repeat(37)));
        assertThrows(ResponseStatusException.class,()->StaffService.validateNewPassword(" ".repeat(15)));
        assertDoesNotThrow(()->StaffService.validateNewPassword("synthetic-long-password"));
        assertDoesNotThrow(()->StaffService.validateNewPassword("é".repeat(36)));
    }
    @Test void wrongOwnerPasswordPreventsMutation(){
        var jdbc=mock(JdbcTemplate.class);var service=new StaffService(jdbc);
        var actor=new AuthenticatedUser(1L,2L,"0000000000","OWNER");
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(1L),eq(2L))).thenReturn(true);
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<String>>any(),eq(1L),eq(2L)))
            .thenReturn(java.util.List.of(new BCryptPasswordEncoder().encode("synthetic-owner-password")));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.status(actor,3L,new ChangeStatus(false,"wrong"))).getStatusCode().value());
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }
}
