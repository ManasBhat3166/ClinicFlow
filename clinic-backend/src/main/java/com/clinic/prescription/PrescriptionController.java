package com.clinic.prescription;

import static com.clinic.prescription.PrescriptionModels.*;
import java.util.List;

import com.clinic.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/prescriptions")
@PreAuthorize("hasRole('DOCTOR')")
public class PrescriptionController {
    private final PrescriptionService service;
    public PrescriptionController(PrescriptionService service) { this.service=service; }

    @GetMapping("/visits/{visitId}")
    public ResponseEntity<Prescription> get(@AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable("visitId") long visitId) {
        return service.get(user,visitId).map(p -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(p))
            .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @PutMapping("/visits/{visitId}")
    public ResponseEntity<Prescription> save(@AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable("visitId") long visitId,@Valid @RequestBody Draft request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.save(user,visitId,request,false));
    }

    @PostMapping("/visits/{visitId}/finalize")
    public ResponseEntity<Prescription> finalizePrescription(@AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable("visitId") long visitId,@Valid @RequestBody Draft request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.save(user,visitId,request,true));
    }

    @DeleteMapping("/visits/{visitId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void discard(@AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable("visitId") long visitId,@RequestParam("revision") int revision) {
        service.discard(user,visitId,revision);
    }

    @GetMapping("/history/{patientId}")
    public ResponseEntity<List<History>> history(@AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable("patientId") long patientId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.history(user,patientId));
    }

    @GetMapping(value="/visits/{visitId}/pdf", produces=MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> pdf(@AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable("visitId") long visitId) {
        Prescription prescription=service.get(user,visitId)
            .filter(p -> "FINALIZED".equals(p.status()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"No finalized prescription."));
        try {
            byte[] pdf=PrescriptionPdf.render(prescription);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"prescription-"+prescription.id()+".pdf\"")
                .body(pdf);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                "Some characters cannot be exported by the PDF renderer. Use the on-screen print option.");
        }
    }
}
