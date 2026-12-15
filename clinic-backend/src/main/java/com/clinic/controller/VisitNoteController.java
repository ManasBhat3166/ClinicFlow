package com.clinic.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.clinic.dto.VisitNoteRequest;
import com.clinic.entity.VisitNote;
import com.clinic.service.VisitNoteService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/visit-notes")
public class VisitNoteController {

    private final VisitNoteService visitNoteService;

    public VisitNoteController(VisitNoteService visitNoteService) {
        this.visitNoteService = visitNoteService;
    }

    @PreAuthorize(
        "hasRole('DOCTOR') and " +
        "@clinicAccessService.hasOwnVisitAccess(#p0.visitId)"
    )
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VisitNote saveNotes(@Valid @RequestBody VisitNoteRequest request) {
        return visitNoteService.saveNotes(request);
    }

    @PreAuthorize(
        "hasRole('DOCTOR') and " +
        "@clinicAccessService.hasOwnVisitAccess(#p0)"
    )
    @GetMapping("/{visitId}")
    public ResponseEntity<VisitNote> getNotes(
            @PathVariable Long visitId) {

        VisitNote note = visitNoteService.getNotes(visitId);

        if (note == null) {
            return ResponseEntity.noContent().build();
        }

        return ResponseEntity.ok(note);
    }
}