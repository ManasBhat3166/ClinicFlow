package com.clinic.appointment;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class AppointmentModels {
    private AppointmentModels() {}

    public record Booking(@NotNull @Positive Long patientId,
                          @NotNull @Positive Long doctorId,
                          @NotNull LocalDate date,
                          @NotNull LocalTime time,
                          @Size(max=200) String reason) {}
    public record Reschedule(@NotNull @Positive Integer revision,
                             @NotNull LocalDate date, @NotNull LocalTime time,
                             @Size(max=200) String reason) {}
    public record Action(@NotNull @Positive Integer revision) {}
    public record Appointment(long id, long patientId, long doctorId,
                              String patientName, String doctorName,
                              LocalDate date, LocalTime time, String status, String reason,
                              int revision, Long tokenId, Integer tokenNumber, String tokenStatus) {}
    public record Slots(LocalDate date, LocalTime start, LocalTime end, boolean defaultHours,
                        List<LocalTime> available) {}
}
