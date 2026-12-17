package com.clinic.delivery;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import java.io.Console;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.Arrays;

/**
 * Offline initializer, invoked only by the explicit CLI command. No HTTP route.
 * Connects only to a new, named local deployment database; no cleartext passwords
 * are written to SQL, to disk or to command arguments.
 */
public final class ClinicBootstrap {
    private ClinicBootstrap() {}

    static boolean validDatabase(String name) {
        return name != null && name.matches("mediqueue_(demo|clinic)_[a-z0-9_]{1,35}");
    }

    static boolean validMobile(String value) { return value != null && value.matches("[0-9]{10,15}"); }

    static boolean validPassword(String value) {
        return value != null && !value.isBlank() && value.codePointCount(0,value.length()) >= 15 &&
            value.getBytes(StandardCharsets.UTF_8).length <= 72 && value.indexOf('\0') < 0;
    }

    private static String text(Console console,String label,int max) {
        String value=console.readLine("%s: ",label);
        if(value==null || value.isBlank() || value.strip().length()>max)
            throw new IllegalArgumentException("Required field is missing or too long: "+label);
        return value.strip();
    }

    private static String hash(Console console,String label) {
        char[] first=console.readPassword("%s (15+ chars, <=72 UTF-8 bytes): ",label);
        char[] repeat=null;
        try {
            if(first==null || !validPassword(new String(first))) throw new IllegalArgumentException("Choose a valid long password.");
            repeat=console.readPassword("Confirm %s: ",label);
            if(repeat==null || !Arrays.equals(first,repeat)) throw new IllegalArgumentException("Passwords did not match.");
            return new BCryptPasswordEncoder(12).encode(new String(first));
        } finally {
            if(first!=null)Arrays.fill(first,'\0');
            if(repeat!=null)Arrays.fill(repeat,'\0');
        }
    }

    public static void run(String[] args) {
        if(args.length!=3 || !validDatabase(args[1]) || !args[2].matches("[a-zA-Z0-9_]{1,63}"))
            throw new IllegalArgumentException("Use --initialize-clinic <new mediqueue_demo_* or mediqueue_clinic_* database> <local DBA role>.");
        Console console=System.console();
        if(console==null)throw new IllegalStateException("Run interactively in a real terminal. Setup requires hidden password input.");
        String database=args[1], admin=args[2];
        boolean demo=database.startsWith("mediqueue_demo_");
        char[] dbPassword=console.readPassword("PostgreSQL password for %s: ",admin);
        if(dbPassword==null)throw new IllegalArgumentException("Setup cancelled.");
        try(Connection connection=DriverManager.getConnection("jdbc:postgresql://localhost:5432/"+database,
            admin,new String(dbPassword))) {
            Arrays.fill(dbPassword,'\0');
            connection.setAutoCommit(false);
            try {
                // Check the actual database before prompting for the account credentials.
                try (Statement st=connection.createStatement(); ResultSet rs=st.executeQuery("SELECT current_database()")) {
                    if(!rs.next() || !database.equals(rs.getString(1)))throw new SQLException("Unexpected database.");
                }
                requireEmpty(connection);
                String clinicName=demo?"MediQueue Demo Clinic":text(console,"Clinic name",150);
                String ownerName=demo?"Demo Clinic Owner":text(console,"Owner name",120);
                String ownerMobile=demo?"0000000901":text(console,"Owner's login mobile (10–15 digits)",15);
                if(!validMobile(ownerMobile))throw new IllegalArgumentException("Invalid mobile number.");
                console.printf("Owner mobile: %s%n",ownerMobile);
                String ownerHash=hash(console,"Owner password");
                String doctorHash=null, receptionHash=null;
                if(demo){
                    console.printf("Demo doctor mobile: 0000000902%n");
                    doctorHash=hash(console,"Demo doctor password");
                    console.printf("Demo receptionist mobile: 0000000903%n");
                    receptionHash=hash(console,"Demo receptionist password");
                }
                long clinic=initialize(connection,demo,clinicName,ownerName,ownerMobile,ownerHash,doctorHash,receptionHash);
                connection.commit();
                console.printf("Initialized %s. Clinic ID: %d. Owner mobile: %s%n",database,clinic,ownerMobile);
                if(demo)console.printf("Synthetic demo only. Doctor 0000000902; Receptionist 0000000903. Use the passwords you just selected.%n");
            } catch(Exception ex) {
                connection.rollback();
                throw ex;
            }
        } catch (SQLException ex) {
            // No connection passwords or raw SQL exceptions are printed.
            throw new IllegalStateException("Database setup failed (SQL state "+ex.getSQLState()+"). No seed records committed. Inspect the new database locally.");
        } finally { Arrays.fill(dbPassword,'\0'); }
    }

    static void requireEmpty(Connection c) throws SQLException {
        try(Statement s=c.createStatement()){
            s.execute("LOCK TABLE public.clinics, public.users, public.clinic_settings, public.doctors, public.patients, public.tokens, public.visits, public.visit_notes, public.appointments, public.prescriptions, public.prescription_items, public.bills, public.bill_items, public.staff_account_events IN EXCLUSIVE MODE");
            try(ResultSet r=s.executeQuery("""
                SELECT EXISTS (
                  SELECT 1 FROM public.clinics UNION ALL SELECT 1 FROM public.users
                  UNION ALL SELECT 1 FROM public.clinic_settings UNION ALL SELECT 1 FROM public.doctors
                  UNION ALL SELECT 1 FROM public.patients UNION ALL SELECT 1 FROM public.tokens
                  UNION ALL SELECT 1 FROM public.visits UNION ALL SELECT 1 FROM public.visit_notes
                  UNION ALL SELECT 1 FROM public.appointments UNION ALL SELECT 1 FROM public.prescriptions
                  UNION ALL SELECT 1 FROM public.prescription_items UNION ALL SELECT 1 FROM public.bills
                  UNION ALL SELECT 1 FROM public.bill_items UNION ALL SELECT 1 FROM public.staff_account_events
                )
                """)) {
                r.next();if(r.getBoolean(1))throw new IllegalStateException("Database is not empty. Refusing to add bootstrap data.");
            }
        }
    }

    private static PreparedStatement statement(Connection c,String sql,Object... args)throws SQLException{
        PreparedStatement s=c.prepareStatement(sql);
        try {for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);return s;}
        catch(SQLException e){s.close();throw e;}
    }

    private static long insert(Connection c,String sql,Object...args)throws SQLException{
        try(PreparedStatement s=statement(c,sql,args);ResultSet r=s.executeQuery()){
            if(!r.next())throw new SQLException("Insert did not return an ID");return r.getLong(1);
        }
    }
    private static void update(Connection c,String sql,Object...args)throws SQLException{
        try(PreparedStatement s=statement(c,sql,args)){s.executeUpdate();}
    }

    /** Caller owns the transaction. Only used by the local CLI and disposable test. */
    static long initialize(Connection c,boolean demo,String clinicName,String ownerName,String ownerMobile,
                           String ownerHash,String doctorHash,String receptionHash)throws SQLException{
        requireEmpty(c);
        long clinic=insert(c,"INSERT INTO public.clinics(name) VALUES(?) RETURNING id",clinicName);
        long owner=insert(c,"INSERT INTO public.users(clinic_id,name,mobile,password_hash,role,active) VALUES(?,?,?,?,'OWNER',true) RETURNING id",
            clinic,ownerName,ownerMobile,ownerHash);
        update(c,"INSERT INTO public.clinic_settings(clinic_id,online_booking,daily_token_limit,opd_start,opd_end) VALUES(?,?,60,TIME '09:00',TIME '17:00')",clinic,demo);
        if(!demo)return clinic;
        long user=insert(c,"INSERT INTO public.users(clinic_id,name,mobile,password_hash,role,active) VALUES(?,'Dr. Demo','0000000902',?,'DOCTOR',true) RETURNING id",clinic,doctorHash);
        update(c,"INSERT INTO public.users(clinic_id,name,mobile,password_hash,role,active) VALUES(?,'Demo Receptionist','0000000903',?,'RECEPTION',true)",clinic,receptionHash);
        long doctor=insert(c,"INSERT INTO public.doctors(clinic_id,user_id,name,specialization,active) VALUES(?,?,'Dr. Demo','General OPD',true) RETURNING id",clinic,user);
        long p1=insert(c,"INSERT INTO public.patients(clinic_id,name,mobile) VALUES(?,'Demo Patient A','0000000911') RETURNING id",clinic);
        long p2=insert(c,"INSERT INTO public.patients(clinic_id,name,mobile) VALUES(?,'Demo Patient B','0000000912') RETURNING id",clinic);
        long p3=insert(c,"INSERT INTO public.patients(clinic_id,name,mobile) VALUES(?,'Demo Patient C','0000000913') RETURNING id",clinic);
        long p4=insert(c,"INSERT INTO public.patients(clinic_id,name,mobile) VALUES(?,'Demo Patient D','0000000914') RETURNING id",clinic);
        update(c,"INSERT INTO public.tokens(clinic_id,doctor_id,patient_id,token_date,token_number,source,status) VALUES(?,?,?,CURRENT_DATE,1,'WALK_IN','CALLED')",clinic,doctor,p1);
        update(c,"INSERT INTO public.tokens(clinic_id,doctor_id,patient_id,token_date,token_number,source,status) VALUES(?,?,?,CURRENT_DATE,2,'WALK_IN','WAITING')",clinic,doctor,p2);
        update(c,"INSERT INTO public.tokens(clinic_id,doctor_id,patient_id,token_date,token_number,source,status) VALUES(?,?,?,CURRENT_DATE,3,'WALK_IN','WAITING')",clinic,doctor,p3);
        update(c,"INSERT INTO public.appointments(clinic_id,doctor_id,patient_id,appointment_date,appointment_time,created_by,reason) VALUES(?,?,?,CURRENT_DATE+1,TIME '10:00',?,'Synthetic appointment')",clinic,doctor,p4,owner);
        long token=insert(c,"INSERT INTO public.tokens(clinic_id,doctor_id,patient_id,token_date,token_number,source,status) VALUES(?,?,?,CURRENT_DATE-1,1,'WALK_IN','COMPLETED') RETURNING id",clinic,doctor,p4);
        long visit=insert(c,"INSERT INTO public.visits(clinic_id,token_id,patient_id,doctor_id,visit_date,started_at,completed_at) VALUES(?,?,?,?,CURRENT_DATE-1+TIME '10:00',CURRENT_DATE-1+TIME '10:00',CURRENT_DATE-1+TIME '10:15') RETURNING id",clinic,token,p4,doctor);
        update(c,"INSERT INTO public.visit_notes(visit_id,symptoms,diagnosis,advice) VALUES(?,'Synthetic example only','No clinical diagnosis','No clinical treatment')",visit);
        long bill=insert(c,"""
            INSERT INTO public.bills(clinic_id,visit_id,patient_id,doctor_id,clinic_name,patient_name,doctor_name,consultation_date,
                subtotal_paise,created_by,issued_date,created_at)
            VALUES(?,?,?,?,?,'Demo Patient D','Dr. Demo',CURRENT_DATE-1,35000,?,CURRENT_DATE-1,CURRENT_DATE-1+TIME '10:20')
            RETURNING id
            """,clinic,visit,p4,doctor,clinicName,owner);
        update(c,"INSERT INTO public.bill_items(bill_id,position,description,quantity,unit_paise) VALUES(?,1,'Consultation fee',1,35000)",bill);
        return clinic;
    }
}
