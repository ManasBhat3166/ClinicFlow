package com.clinic.billing;

import static com.clinic.billing.BillingModels.*;
import java.time.LocalDate;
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
@RequestMapping("/api/billing")
@PreAuthorize("hasAnyRole('OWNER','RECEPTION')")
public class BillingController {
    private final BillingService service;
    public BillingController(BillingService service) { this.service=service; }

    private <T> ResponseEntity<T> ok(T data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(data);
    }

    @GetMapping("/workspace")
    public ResponseEntity<Workspace> workspace(@AuthenticationPrincipal AuthenticatedUser user,
        @RequestParam("date") @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date,
        @RequestParam(value="patientId",required=false) Long patientId) {
        return ok(service.workspace(user,date,patientId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Bill> get(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable("id") long id) {
        return ok(service.get(user,id));
    }

    @PostMapping
    public ResponseEntity<Bill> create(@AuthenticationPrincipal AuthenticatedUser user,@Valid @RequestBody CreateBill body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(service.create(user,body));
    }

    @PostMapping("/{id}/pay")
    public ResponseEntity<Bill> pay(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable("id") long id,@Valid @RequestBody Payment body) {
        return ok(service.pay(user,id,body));
    }

    @PatchMapping("/{id}/void")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<Bill> voidBill(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable("id") long id,@Valid @RequestBody VoidBill body) {
        return ok(service.voidBill(user,id,body));
    }

    @GetMapping(value="/{id}/pdf",produces=MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> pdf(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable("id") long id) {
        Bill bill=service.get(user,id);
        try {
            String prefix="PAID".equals(bill.status())?"receipt-":("VOID".equals(bill.status())?"void-":"bill-");
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+prefix+id+".pdf\"")
                .body(BillingPdf.render(bill));
        } catch(IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                "Some characters cannot be exported by the PDF renderer. Use Print / Save as PDF instead.");
        }
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String,String>> handle(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("message",ex.getReason()==null?"Billing operation failed.":ex.getReason()));
    }
}
