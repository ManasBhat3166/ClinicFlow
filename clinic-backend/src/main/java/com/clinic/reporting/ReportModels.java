package com.clinic.reporting;

import java.time.LocalDate;
import java.util.List;

public final class ReportModels {
    private ReportModels() {}

    public record Summary(long patients, long tokens, long consultations,
                          long appointments, long paidBills, long collectedPaise,
                          long issuedBills, long issuedPaise,
                          long unpaidIssuedBills, long unpaidIssuedPaise,
                          long outstandingBills, long outstandingPaise) {}
    public record Day(LocalDate date, long patients, long tokens, long consultations,
                      long appointments, long paidBills, long collectedPaise) {}
    public record Doctor(long doctorId, String doctorName, boolean active,
                         long tokens, long consultations, long appointments,
                         long paidBills, long collectedPaise) {}
    public record AppointmentStatus(String status, long count) {}
    public record PaymentMethod(String method, long count, long collectedPaise) {}
    public record Report(LocalDate from, LocalDate to, Summary summary,
                         List<Day> days, List<Doctor> doctors,
                         List<AppointmentStatus> appointmentStatuses, List<PaymentMethod> paymentMethods) {}
}
