package com.clinic.prescription;

import java.time.LocalDate;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public final class PrescriptionModels {
    private PrescriptionModels() {}

    public record Medicine(
        @NotBlank @Size(max=160) String medicineName,
        @NotBlank @Size(max=100) String dosage,
        @NotBlank @Size(max=100) String frequency,
        @NotBlank @Size(max=100) String route,
        @NotBlank @Size(max=100) String duration,
        @NotNull @Size(max=500) String instructions
    ) {}

    public record Draft(
        @NotNull @Min(0) Integer revision,
        LocalDate followUpDate,
        @NotNull @Size(max=2000) String generalInstructions,
        @NotNull @Size(min=1,max=20) List<@NotNull @Valid Medicine> medicines
    ) {}

    public record Prescription(
        long id, long visitId, String status, int revision,
        LocalDate followUpDate, String generalInstructions, String issuedAt,
        String clinicName, String clinicAddress, String clinicPhone,
        String doctorName, String doctorSpecialization, String patientName,
        List<Medicine> medicines
    ) {}

    public record History(
        long visitId, String visitDate, String completedAt, String doctorName,
        String symptoms, String diagnosis, String legacyPrescription, String advice,
        String prescriptionStatus
    ) {}
}
