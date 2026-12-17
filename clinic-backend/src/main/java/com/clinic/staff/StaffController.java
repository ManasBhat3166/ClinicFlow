package com.clinic.staff;

import static com.clinic.staff.StaffModels.*;
import java.util.Map;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.security.AuthenticatedUser;

@RestController
@RequestMapping("/api/staff")
@PreAuthorize("hasRole('OWNER')")
public class StaffController {
    private final StaffService service;
    public StaffController(StaffService service){this.service=service;}

    private <T> ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}

    @GetMapping
    public ResponseEntity<Directory> directory(@AuthenticationPrincipal AuthenticatedUser user){return ok(service.directory(user));}
    @PostMapping
    public ResponseEntity<Staff> create(@AuthenticationPrincipal AuthenticatedUser user,@Valid @RequestBody CreateReceptionist input){
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(service.create(user,input));
    }
    @PatchMapping("/{id}/status")
    public ResponseEntity<Staff> status(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable("id") long id,@Valid @RequestBody ChangeStatus input){
        return ok(service.status(user,id,input));
    }
    @PostMapping("/{id}/password")
    public ResponseEntity<Staff> reset(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable("id") long id,@Valid @RequestBody ResetPassword input){
        return ok(service.reset(user,id,input));
    }
    @PostMapping("/my-password")
    public ResponseEntity<Map<String,String>> own(@AuthenticationPrincipal AuthenticatedUser user,@Valid @RequestBody ChangeOwnPassword input){
        service.changeOwnPassword(user,input);
        return ok(Map.of("message","Password changed. Sign in again."));
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String,String>> handle(ResponseStatusException ex){
        return ResponseEntity.status(ex.getStatusCode()).cacheControl(CacheControl.noStore())
            .body(Map.of("message",ex.getReason()==null?"Staff operation failed.":ex.getReason()));
    }
}
