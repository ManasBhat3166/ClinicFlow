package com.clinic.security;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Reject JWTs that no longer match the persisted account. */
@Service
public class SessionGuard {
    private final JdbcTemplate jdbc;
    public SessionGuard(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    public boolean current(Long userId,Long clinicId,String mobile,String role,Long version) {
        if(userId==null || clinicId==null || mobile==null || role==null || version==null || version<0 ||
                !java.util.Set.of("OWNER","DOCTOR","RECEPTION").contains(role)) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM public.users
                WHERE id=? AND clinic_id=? AND mobile=? AND role=? AND active=true AND session_version=?)
            """,Boolean.class,userId,clinicId,mobile,role,version));
    }
}
