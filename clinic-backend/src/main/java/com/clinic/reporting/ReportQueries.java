package com.clinic.reporting;

/** All selected-period data depends on an authenticated clinic id and date bounds.
 *  Timestamp dates follow the existing PostgreSQL session/clinic time zone.
 *  These queries never change or lock operational records. */
final class ReportQueries {
    private ReportQueries() {}

    static final String BASE = """
        WITH bounds AS (
            SELECT CAST(? AS bigint) AS clinic, CAST(? AS date) AS first_day, CAST(? AS date)+1 AS after_day
        ), queue_rows AS (
            SELECT t.token_date AS day,t.patient_id,t.doctor_id
            FROM public.tokens t JOIN bounds b ON t.clinic_id=b.clinic
            JOIN public.patients p ON p.id=t.patient_id AND p.clinic_id=t.clinic_id
            JOIN public.doctors d ON d.id=t.doctor_id AND d.clinic_id=t.clinic_id
            WHERE t.token_date>=b.first_day AND t.token_date<b.after_day
                AND t.status NOT IN ('CANCELLED','NO_SHOW')
        ), consultation_rows AS (
            SELECT v.completed_at::date AS day,v.doctor_id
            FROM public.visits v JOIN bounds b ON v.clinic_id=b.clinic
            JOIN public.tokens t ON t.id=v.token_id AND t.clinic_id=v.clinic_id
                AND t.patient_id=v.patient_id AND t.doctor_id=v.doctor_id AND t.status='COMPLETED'
            JOIN public.patients p ON p.id=v.patient_id AND p.clinic_id=v.clinic_id
            JOIN public.doctors d ON d.id=v.doctor_id AND d.clinic_id=v.clinic_id
            WHERE v.completed_at>=b.first_day AND v.completed_at<b.after_day
        ), appointment_rows AS (
            SELECT a.appointment_date AS day,a.doctor_id,
                CASE WHEN a.status='CHECKED_IN' AND t.status IN ('COMPLETED','IN_PROGRESS','CANCELLED','NO_SHOW','SKIPPED')
                    THEN t.status ELSE a.status END AS status
            FROM public.appointments a JOIN bounds b ON a.clinic_id=b.clinic
            JOIN public.doctors d ON d.id=a.doctor_id AND d.clinic_id=a.clinic_id
            JOIN public.patients p ON p.id=a.patient_id AND p.clinic_id=a.clinic_id
            LEFT JOIN public.tokens t ON t.id=a.token_id AND t.clinic_id=a.clinic_id
                AND t.patient_id=a.patient_id AND t.doctor_id=a.doctor_id
            WHERE a.appointment_date>=b.first_day AND a.appointment_date<b.after_day
        ), payment_rows AS (
            SELECT r.paid_at::date AS day,r.doctor_id,r.payment_method,r.total_paise
            FROM public.bills r JOIN bounds b ON r.clinic_id=b.clinic
            WHERE r.status='PAID' AND r.paid_at>=b.first_day AND r.paid_at<b.after_day
        ), issued_rows AS (
            SELECT r.total_paise,r.status FROM public.bills r JOIN bounds b ON r.clinic_id=b.clinic
            WHERE r.issued_date>=b.first_day AND r.issued_date<b.after_day AND r.status<>'VOID'
        ), outstanding_rows AS (
            SELECT r.total_paise FROM public.bills r JOIN bounds b ON r.clinic_id=b.clinic
            WHERE r.status='UNPAID'
        )
        """;

    static final String SUMMARY_ROWS = """
        SELECT (SELECT count(DISTINCT patient_id) FROM queue_rows) AS patients,
               (SELECT count(*) FROM queue_rows) AS tokens,
               (SELECT count(*) FROM consultation_rows) AS consultations,
               (SELECT count(*) FROM appointment_rows) AS appointments,
               (SELECT count(*) FROM payment_rows) AS paid_bills,
               (SELECT coalesce(sum(total_paise),0) FROM payment_rows) AS collected_paise,
               (SELECT count(*) FROM issued_rows) AS issued_bills,
               (SELECT coalesce(sum(total_paise),0) FROM issued_rows) AS issued_paise,
               (SELECT count(*) FROM issued_rows WHERE status='UNPAID') AS unpaid_issued_bills,
               (SELECT coalesce(sum(total_paise),0) FROM issued_rows WHERE status='UNPAID') AS unpaid_issued_paise,
               (SELECT count(*) FROM outstanding_rows) AS outstanding_bills,
               (SELECT coalesce(sum(total_paise),0) FROM outstanding_rows) AS outstanding_paise
        """;

    static final String DAY_ROWS = """
        WITH calendar AS (
            SELECT b.first_day+g.n AS day FROM bounds b
            CROSS JOIN LATERAL generate_series(0,b.after_day-b.first_day-1) AS g(n)
        ), q AS (
            SELECT day,count(DISTINCT patient_id) AS patients,count(*) AS tokens FROM queue_rows GROUP BY day
        ), v AS (
            SELECT day,count(*) AS consultations FROM consultation_rows GROUP BY day
        ), a AS (
            SELECT day,count(*) AS appointments FROM appointment_rows GROUP BY day
        ), p AS (
            SELECT day,count(*) AS paid_bills,sum(total_paise) AS collected_paise FROM payment_rows GROUP BY day
        )
        SELECT c.day,coalesce(q.patients,0) AS patients,coalesce(q.tokens,0) AS tokens,
               coalesce(v.consultations,0) AS consultations,coalesce(a.appointments,0) AS appointments,
               coalesce(p.paid_bills,0) AS paid_bills,coalesce(p.collected_paise,0) AS collected_paise
        FROM calendar c LEFT JOIN q USING(day) LEFT JOIN v USING(day)
        LEFT JOIN a USING(day) LEFT JOIN p USING(day) ORDER BY c.day
        """;

    static final String DOCTOR_ROWS = """
        WITH q AS (SELECT doctor_id,count(*) AS tokens FROM queue_rows GROUP BY doctor_id),
        v AS (SELECT doctor_id,count(*) AS consultations FROM consultation_rows GROUP BY doctor_id),
        a AS (SELECT doctor_id,count(*) AS appointments FROM appointment_rows GROUP BY doctor_id),
        p AS (SELECT doctor_id,count(*) AS paid_bills,sum(total_paise) AS collected_paise FROM payment_rows GROUP BY doctor_id)
        SELECT d.id AS doctor_id,d.name AS doctor_name,coalesce(d.active,false) AS active,
               coalesce(q.tokens,0) AS tokens,coalesce(v.consultations,0) AS consultations,
               coalesce(a.appointments,0) AS appointments,coalesce(p.paid_bills,0) AS paid_bills,
               coalesce(p.collected_paise,0) AS collected_paise
        FROM public.doctors d JOIN bounds b ON d.clinic_id=b.clinic
        LEFT JOIN q ON q.doctor_id=d.id LEFT JOIN v ON v.doctor_id=d.id
        LEFT JOIN a ON a.doctor_id=d.id LEFT JOIN p ON p.doctor_id=d.id
        WHERE q.doctor_id IS NOT NULL OR v.doctor_id IS NOT NULL OR a.doctor_id IS NOT NULL OR p.doctor_id IS NOT NULL
        ORDER BY consultations DESC,collected_paise DESC,d.name,d.id
        """;

    static final String APPOINTMENT_ROWS = """
        WITH statuses(status,position) AS (VALUES ('BOOKED',1),('CHECKED_IN',2),('IN_PROGRESS',3),
            ('COMPLETED',4),('CANCELLED',5),('NO_SHOW',6),('SKIPPED',7)),
        totals AS (SELECT status,count(*) AS count FROM appointment_rows GROUP BY status)
        SELECT s.status,s.position,coalesce(t.count,0) AS count
        FROM statuses s LEFT JOIN totals t ON t.status=s.status ORDER BY s.position
        """;

    static final String PAYMENT_ROWS = """
        WITH methods(method,position) AS (VALUES ('CASH',1),('UPI',2),('CARD',3)),
        totals AS (SELECT payment_method,count(*) AS count,sum(total_paise) AS collected_paise
            FROM payment_rows GROUP BY payment_method)
        SELECT m.method,m.position,coalesce(t.count,0) AS count,coalesce(t.collected_paise,0) AS collected_paise
        FROM methods m LEFT JOIN totals t ON t.payment_method=m.method ORDER BY m.position
        """;

    // One SQL statement provides a consistent snapshot without requiring a custom
    // transaction isolation setting on the application's existing JPA transaction manager.
    static final String REPORT = BASE
        + ", summary_rows AS (" + SUMMARY_ROWS + ")"
        + ", day_rows AS (" + DAY_ROWS + ")"
        + ", doctor_rows AS (" + DOCTOR_ROWS + ")"
        + ", status_rows AS (" + APPOINTMENT_ROWS + ")"
        + ", method_rows AS (" + PAYMENT_ROWS + ")"
        + """
        SELECT 0 AS kind,0 AS position,NULL::date AS day,NULL::bigint AS doctor_id,
               NULL::text AS label,NULL::boolean AS active,
               patients,tokens,consultations,appointments,paid_bills,collected_paise,
               issued_bills,issued_paise,unpaid_issued_bills,unpaid_issued_paise,outstanding_bills,outstanding_paise,
               NULL::bigint AS category_count
        FROM summary_rows
        UNION ALL
        SELECT 1,0,day,NULL,NULL,NULL,patients,tokens,consultations,appointments,paid_bills,collected_paise,
               NULL,NULL,NULL,NULL,NULL,NULL,NULL FROM day_rows
        UNION ALL
        SELECT 2,0,NULL,doctor_id,doctor_name,active,NULL,tokens,consultations,appointments,paid_bills,collected_paise,
               NULL,NULL,NULL,NULL,NULL,NULL,NULL FROM doctor_rows
        UNION ALL
        SELECT 3,position,NULL,NULL,status,NULL,NULL,NULL,NULL,NULL,NULL,NULL,
               NULL,NULL,NULL,NULL,NULL,NULL,count FROM status_rows
        UNION ALL
        SELECT 4,position,NULL,NULL,method,NULL,NULL,NULL,NULL,NULL,NULL,collected_paise,
               NULL,NULL,NULL,NULL,NULL,NULL,count FROM method_rows
        ORDER BY kind,position,day,consultations DESC,collected_paise DESC,label,doctor_id
        """;
}
