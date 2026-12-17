package com.clinic.delivery;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import java.sql.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="SPRING_DATASOURCE_URL",matches="jdbc:postgresql://localhost:5432/clinicflow_phase9_test")
class ClinicBootstrapDatabaseTest {
    private static int count(Connection c,String table)throws SQLException{
        try(Statement s=c.createStatement(); ResultSet r=s.executeQuery("SELECT count(*) FROM public."+table)){r.next();return r.getInt(1);}
    }
    @Test void emptyClinicAndDemoSetupAreIsolatedAndRejectRepeatInitialization()throws Exception{
        try(Connection c=DriverManager.getConnection(System.getenv("SPRING_DATASOURCE_URL"),System.getenv("SPRING_DATASOURCE_USERNAME"),System.getenv("SPRING_DATASOURCE_PASSWORD"))){
            c.setAutoCommit(false);
            try {
                try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT current_database()")){
                    r.next();assertEquals("clinicflow_phase9_test",r.getString(1));
                }
                var bcrypt=new BCryptPasswordEncoder(4);
                String hash=bcrypt.encode("synthetic-test-password");
                long clinic=ClinicBootstrap.initialize(c,false,"Test clinic","Test owner","0000000901",hash,null,null);
                assertTrue(clinic>0);assertEquals(1,count(c,"users"));assertEquals(1,count(c,"clinic_settings"));assertEquals(0,count(c,"patients"));
                assertThrows(IllegalStateException.class,()->ClinicBootstrap.initialize(c,false,"Other","Other","0000000904",hash,null,null));
                c.rollback();
                ClinicBootstrap.initialize(c,true,"Synthetic demo","Demo owner","0000000901",hash,hash,hash);
                try(Statement s=c.createStatement()){s.execute("SET CONSTRAINTS ALL IMMEDIATE");}
                assertEquals(1,count(c,"clinics"));assertEquals(3,count(c,"users"));assertEquals(1,count(c,"doctors"));
                assertEquals(4,count(c,"patients"));assertEquals(4,count(c,"tokens"));assertEquals(1,count(c,"appointments"));
                assertEquals(1,count(c,"visits"));assertEquals(1,count(c,"visit_notes"));assertEquals(1,count(c,"bills"));assertEquals(1,count(c,"bill_items"));
                try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT password_hash FROM public.users")){
                    while(r.next())assertTrue(bcrypt.matches("synthetic-test-password",r.getString(1)));
                }
            }finally{c.rollback();}
        }
    }
}
