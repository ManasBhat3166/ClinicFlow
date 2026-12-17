package com.clinic.staff;

import static com.clinic.staff.StaffModels.*;
import static org.junit.jupiter.api.Assertions.*;
import com.clinic.security.AuthenticatedUser;
import com.clinic.security.SessionGuard;
import java.sql.DriverManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

@EnabledIfEnvironmentVariable(named="SPRING_DATASOURCE_URL",matches="jdbc:postgresql://localhost:5432/clinicflow_phase[89]_test")
class StaffDatabaseTest {
    @Test void lifecycleRevocationIsolationAndAudit() throws Exception {
        try(var connection=DriverManager.getConnection(System.getenv("SPRING_DATASOURCE_URL"),
             System.getenv("SPRING_DATASOURCE_USERNAME"),System.getenv("SPRING_DATASOURCE_PASSWORD"))){
            connection.setAutoCommit(false);
            try {
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
                assertTrue(java.util.Set.of("clinicflow_phase8_test","clinicflow_phase9_test").contains(jdbc.queryForObject("SELECT current_database()",String.class)));
                var bcrypt=new BCryptPasswordEncoder();
                String ownerPassword="synthetic-owner-passphrase";
                long clinic=jdbc.queryForObject("INSERT INTO public.clinics(name) VALUES('Staff test clinic') RETURNING id",Long.class);
                long other=jdbc.queryForObject("INSERT INTO public.clinics(name) VALUES('Staff test other clinic') RETURNING id",Long.class);
                long owner=jdbc.queryForObject("INSERT INTO public.users(clinic_id,name,mobile,role,active,password_hash) VALUES(?,'Test owner','0000000000','OWNER',true,?) RETURNING id",Long.class,clinic,bcrypt.encode(ownerPassword));
                long outsider=jdbc.queryForObject("INSERT INTO public.users(clinic_id,name,mobile,role,active) VALUES(?,'Other receptionist','0000000001','RECEPTION',true) RETURNING id",Long.class,other);
                var actor=new AuthenticatedUser(owner,clinic,"0000000000","OWNER");
                var service=new StaffService(jdbc);var guard=new SessionGuard(jdbc);
                var staff=service.create(actor,new CreateReceptionist("Test reception","0000000001","synthetic-reception-password",ownerPassword));
                long id=staff.id();
                assertTrue(staff.active());assertEquals("RECEPTION",staff.role());
                assertTrue(bcrypt.matches("synthetic-reception-password",jdbc.queryForObject("SELECT password_hash FROM public.users WHERE id=?",String.class,id)));
                assertTrue(guard.current(id,clinic,staff.mobile(),staff.role(),0L));
                assertFalse(service.status(actor,id,new ChangeStatus(false,ownerPassword)).active());
                assertFalse(guard.current(id,clinic,staff.mobile(),staff.role(),0L));
                assertTrue(service.status(actor,id,new ChangeStatus(true,ownerPassword)).active());
                assertFalse(guard.current(id,clinic,staff.mobile(),staff.role(),0L));
                assertTrue(guard.current(id,clinic,staff.mobile(),staff.role(),2L));
                service.reset(actor,id,new ResetPassword("synthetic-replacement-password",ownerPassword));
                assertFalse(guard.current(id,clinic,staff.mobile(),staff.role(),2L));
                assertTrue(guard.current(id,clinic,staff.mobile(),staff.role(),3L));
                assertTrue(bcrypt.matches("synthetic-replacement-password",jdbc.queryForObject("SELECT password_hash FROM public.users WHERE id=?",String.class,id)));
                assertEquals(404,assertThrows(ResponseStatusException.class,()->service.reset(actor,outsider,new ResetPassword("synthetic-replacement-password",ownerPassword))).getStatusCode().value());
                assertEquals(1,service.directory(actor).staff().size());
                assertEquals(4,service.directory(actor).events().size());
                service.changeOwnPassword(actor,new ChangeOwnPassword(ownerPassword,"synthetic-new-owner-password"));
                assertFalse(guard.current(owner,clinic,actor.mobile(),actor.role(),0L));
                assertTrue(guard.current(owner,clinic,actor.mobile(),actor.role(),1L));
                assertEquals(5,service.directory(actor).events().size());
            } finally {connection.rollback();}
        }
    }
}
