package com.clinic.appointment;

import static com.clinic.appointment.AppointmentModels.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.security.AuthenticatedUser;

@RestController
@RequestMapping("/api/appointments")
@PreAuthorize("hasAnyRole('OWNER','RECEPTION','DOCTOR')")
public class AppointmentController {
    private final AppointmentService service;
    public AppointmentController(AppointmentService service) { this.service=service; }

    private <T> ResponseEntity<T> result(T data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(data);
    }

    @GetMapping
    public ResponseEntity<List<Appointment>> list(@AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam("date") @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(value="doctorId",required=false) Long doctorId) {
        return result(service.list(user,date,doctorId));
    }

    @GetMapping("/slots")
    @PreAuthorize("hasAnyRole('OWNER','RECEPTION')")
    public ResponseEntity<Slots> slots(@AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam("doctorId") long doctorId,
            @RequestParam("date") @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date) {
        return result(service.slots(user,doctorId,date));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER','RECEPTION')")
    public ResponseEntity<Appointment> book(@AuthenticationPrincipal AuthenticatedUser user,@Valid @RequestBody Booking body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(service.book(user,body));
    }

    @PatchMapping("/{id}/reschedule")
    @PreAuthorize("hasAnyRole('OWNER','RECEPTION')")
    public ResponseEntity<Appointment> reschedule(@AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable("id") long id,@Valid @RequestBody Reschedule body) {
        return result(service.reschedule(user,id,body));
    }

    @PostMapping("/{id}/check-in")
    @PreAuthorize("hasAnyRole('OWNER','RECEPTION')")
    public ResponseEntity<Appointment> checkIn(@AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable("id") long id,@Valid @RequestBody Action body) {
        return result(service.checkIn(user,id,body.revision()));
    }

    @PatchMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('OWNER','RECEPTION')")
    public ResponseEntity<Appointment> cancel(@AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable("id") long id,@Valid @RequestBody Action body) {
        return result(service.cancel(user,id,body.revision(),false));
    }

    @PatchMapping("/{id}/no-show")
    @PreAuthorize("hasAnyRole('OWNER','RECEPTION')")
    public ResponseEntity<Appointment> noShow(@AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable("id") long id,@Valid @RequestBody Action body) {
        return result(service.cancel(user,id,body.revision(),true));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String,String>> handle(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).cacheControl(CacheControl.noStore())
            .body(Map.of("message",ex.getReason()==null?"Appointment operation failed.":ex.getReason()));
    }
}
