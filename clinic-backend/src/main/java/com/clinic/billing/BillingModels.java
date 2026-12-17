package com.clinic.billing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.List;

public final class BillingModels {
    private BillingModels() {}
    public static final long MAX_PAISE=100_000_000L;

    public record Charge(@NotBlank @Size(max=120) String description,
                         @NotNull @Min(1) @Max(100) Integer quantity,
                         @NotNull @Min(1) @Max(MAX_PAISE) Long unitPaise) {}
    public record CreateBill(@NotNull @Positive Long visitId,
                             @NotNull @Min(1) @Max(MAX_PAISE) Long consultationFeePaise,
                             @NotNull @Size(max=10) List<@NotNull @Valid Charge> additionalCharges,
                             @NotNull @Min(0) @Max(MAX_PAISE) Long discountPaise) {}
    public record Payment(@NotNull @Positive Integer revision,
                          @NotNull @Positive @Max(MAX_PAISE) Long amountPaise,
                          @NotBlank @Pattern(regexp="CASH|UPI|CARD") String method,
                          @Size(max=80) String reference) {}
    public record VoidBill(@NotNull @Positive Integer revision,
                           @NotBlank @Size(max=200) String reason) {}

    public record Item(int position,String description,int quantity,long unitPaise,long lineTotalPaise) {}
    public record Amounts(List<Item> items,long subtotalPaise,long discountPaise,long totalPaise) {}
    public record PendingVisit(long visitId,long patientId,String patientName,String doctorName,
                               int tokenNumber,LocalDate consultationDate,String completedAt) {}
    public record Bill(long id,long visitId,long patientId,String patientName,String doctorName,
                       String clinicName,String clinicAddress,String clinicPhone,
                       LocalDate consultationDate,LocalDate issuedDate,String createdAt,
                       long subtotalPaise,long discountPaise,long totalPaise,String status,int revision,
                       String paymentMethod,String paymentReference,String paidAt,
                       String voidReason,String voidedAt,List<Item> items) {}
    public record Workspace(List<PendingVisit> ready,List<Bill> bills) {}
}
