package com.clinic.staff;

import static com.clinic.staff.StaffModels.*;
import static org.springframework.http.HttpStatus.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.security.AuthenticatedUser;

@Service
public class StaffService {
    private final JdbcTemplate jdbc;
    private final BCryptPasswordEncoder bcrypt=new BCryptPasswordEncoder();
    private static final RowMapper<Staff> STAFF=(rs,n)->new Staff(rs.getLong("id"),rs.getString("name"),
        rs.getString("mobile"),rs.getString("role"),rs.getBoolean("active"));

    public StaffService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    private static ResponseStatusException error(org.springframework.http.HttpStatus status,String message) {
        return new ResponseStatusException(status,message);
    }

    private void owner(AuthenticatedUser user) {
        if(user==null || user.userId()==null || user.clinicId()==null || !"OWNER".equals(user.role()))
            throw error(FORBIDDEN,"Only an active clinic owner can manage staff.");
        Boolean active=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.users WHERE id=? AND clinic_id=? AND role='OWNER' AND active=true)
            """,Boolean.class,user.userId(),user.clinicId());
        if(!Boolean.TRUE.equals(active))throw error(FORBIDDEN,"Only an active clinic owner can manage staff.");
    }

    private String confirmedOwner(AuthenticatedUser user,String password) {
        owner(user);
        String hash=jdbc.query("""
            SELECT password_hash FROM public.users WHERE id=? AND clinic_id=? AND role='OWNER' AND active=true FOR UPDATE
            """,(rs,n)->rs.getString(1),user.userId(),user.clinicId()).stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
        if(hash==null || password==null || !matches(password,hash))
            throw error(FORBIDDEN,"Current owner password is incorrect.");
        return hash;
    }

    private boolean matches(String raw,String hash) {
        try { return bcrypt.matches(raw,hash); }
        catch(IllegalArgumentException ex) { return false; }
    }

    static void validateNewPassword(String password) {
        if(password==null || password.isBlank() || password.codePointCount(0,password.length())<15 ||
                password.getBytes(StandardCharsets.UTF_8).length>72 || password.indexOf('\0')>=0)
            throw error(BAD_REQUEST,"Choose a password with at least 15 characters and at most 72 UTF-8 bytes.");
    }

    private Staff target(long clinic,long id,boolean lock) {
        return jdbc.query("""
            SELECT id,name,mobile,role,active FROM public.users
            WHERE clinic_id=? AND id=? AND role IN ('RECEPTION','DOCTOR')
            """+(lock?" FOR UPDATE":""),STAFF,clinic,id).stream().findFirst()
            .orElseThrow(()->error(NOT_FOUND,"Staff account not found in this clinic."));
    }

    private void event(AuthenticatedUser user,long target,String action) {
        jdbc.update("INSERT INTO public.staff_account_events(clinic_id,actor_id,target_id,action) VALUES(?,?,?,?)",
            user.clinicId(),user.userId(),target,action);
    }

    @Transactional(readOnly=true)
    public Directory directory(AuthenticatedUser user) {
        owner(user);
        List<Staff> staff=jdbc.query("""
            SELECT id,name,mobile,role,active FROM public.users WHERE clinic_id=? AND role IN ('RECEPTION','DOCTOR')
            ORDER BY CASE WHEN role='RECEPTION' THEN 0 ELSE 1 END,active DESC,name,id
            """,STAFF,user.clinicId());
        List<Event> events=jdbc.query("""
            SELECT e.id,a.name AS actor_name,t.name AS target_name,e.action,e.created_at
            FROM public.staff_account_events e
            JOIN public.users a ON a.id=e.actor_id AND a.clinic_id=e.clinic_id
            JOIN public.users t ON t.id=e.target_id AND t.clinic_id=e.clinic_id
            WHERE e.clinic_id=? ORDER BY e.id DESC LIMIT 50
            """,(rs,n)->new Event(rs.getLong("id"),rs.getString("actor_name"),rs.getString("target_name"),
                rs.getString("action"),rs.getObject("created_at",java.time.OffsetDateTime.class).toString()),user.clinicId());
        return new Directory(staff,events);
    }

    @Transactional
    public Staff create(AuthenticatedUser user,CreateReceptionist input) {
        confirmedOwner(user,input.ownerPassword());
        validateNewPassword(input.password());
        String name=input.name()==null?"":input.name().strip();
        String mobile=input.mobile()==null?"":input.mobile().strip();
        if(name.isBlank()||name.length()>120||!mobile.matches("[0-9]{10,15}"))
            throw error(BAD_REQUEST,"Enter a name and a valid 10–15 digit mobile number.");
        try {
            Long id=jdbc.queryForObject("""
                INSERT INTO public.users(clinic_id,name,mobile,password_hash,role,active)
                VALUES(?,?,?,?,'RECEPTION',true) RETURNING id
                """,Long.class,user.clinicId(),name,mobile,bcrypt.encode(input.password()));
            event(user,id,"CREATED");
            return target(user.clinicId(),id,false);
        } catch(DuplicateKeyException ex) {
            throw error(CONFLICT,"This mobile number is already registered in your clinic.");
        }
    }

    @Transactional
    public Staff status(AuthenticatedUser user,long id,ChangeStatus input) {
        confirmedOwner(user,input.ownerPassword());
        Staff staff=target(user.clinicId(),id,true);
        if(!"RECEPTION".equals(staff.role()))throw error(BAD_REQUEST,"Manage doctor status from the Doctors page.");
        if(input.active()==null)throw error(BAD_REQUEST,"Choose active or inactive.");
        if(staff.active()==input.active())return staff;
        jdbc.update("UPDATE public.users SET active=? WHERE clinic_id=? AND id=? AND role='RECEPTION'",
            input.active(),user.clinicId(),id);
        event(user,id,input.active()?"ACTIVATED":"DEACTIVATED");
        return target(user.clinicId(),id,false);
    }

    @Transactional
    public Staff reset(AuthenticatedUser user,long id,ResetPassword input) {
        confirmedOwner(user,input.ownerPassword());
        validateNewPassword(input.password());
        target(user.clinicId(),id,true);
        jdbc.update("UPDATE public.users SET password_hash=? WHERE clinic_id=? AND id=? AND role IN ('DOCTOR','RECEPTION')",
            bcrypt.encode(input.password()),user.clinicId(),id);
        event(user,id,"PASSWORD_RESET");
        return target(user.clinicId(),id,false);
    }

    @Transactional
    public void changeOwnPassword(AuthenticatedUser user,ChangeOwnPassword input) {
        String old=confirmedOwner(user,input.currentPassword());
        validateNewPassword(input.newPassword());
        if(matches(input.newPassword(),old))throw error(BAD_REQUEST,"Choose a different new password.");
        jdbc.update("UPDATE public.users SET password_hash=? WHERE id=? AND clinic_id=? AND role='OWNER'",
            bcrypt.encode(input.newPassword()),user.userId(),user.clinicId());
        event(user,user.userId(),"PASSWORD_CHANGED");
    }
}
