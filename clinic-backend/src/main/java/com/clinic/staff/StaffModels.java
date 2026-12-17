package com.clinic.staff;

import jakarta.validation.constraints.*;
import java.util.List;

public final class StaffModels {
    private StaffModels() {}
    public record Staff(long id,String name,String mobile,String role,boolean active) {}
    public record Event(long id,String actorName,String targetName,String action,String createdAt) {}
    public record Directory(List<Staff> staff,List<Event> events) {}

    // Passwords are accepted only as input and are never returned by these endpoints.
    public record CreateReceptionist(@NotBlank @Size(max=120) String name,
        @NotBlank @Pattern(regexp="[0-9]{10,15}") String mobile,
        @NotBlank @Size(max=72) String password,
        @NotBlank @Size(max=256) String ownerPassword) {}
    public record ChangeStatus(@NotNull Boolean active,
        @NotBlank @Size(max=256) String ownerPassword) {}
    public record ResetPassword(@NotBlank @Size(max=72) String password,
        @NotBlank @Size(max=256) String ownerPassword) {}
    public record ChangeOwnPassword(@NotBlank @Size(max=256) String currentPassword,
        @NotBlank @Size(max=72) String newPassword) {}
}
