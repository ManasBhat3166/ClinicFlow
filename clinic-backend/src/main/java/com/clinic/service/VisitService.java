package com.clinic.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clinic.dto.VisitRequest;
import com.clinic.entity.Doctor;
import com.clinic.entity.Token;
import com.clinic.entity.Visit;

import com.clinic.repository.DoctorRepository;
import com.clinic.repository.TokenRepository;
import com.clinic.repository.VisitRepository;
import com.clinic.repository.VisitNoteRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class VisitService {

    private final VisitRepository visitRepository;
    private final com.clinic.prescription.PrescriptionService prescriptionService;
    private final TokenRepository tokenRepository;
    private final DoctorRepository doctorRepository;
    private final VisitNoteRepository visitNoteRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public VisitService(
            VisitRepository visitRepository,
            TokenRepository tokenRepository,
            DoctorRepository doctorRepository,
            VisitNoteRepository visitNoteRepository,
            com.clinic.prescription.PrescriptionService prescriptionService) {
        this.prescriptionService = prescriptionService;

        this.visitRepository = visitRepository;
        this.tokenRepository = tokenRepository;
        this.doctorRepository = doctorRepository;
        this.visitNoteRepository = visitNoteRepository;
    }

    public List<Visit> getPatientVisitHistory(Long patientId) {

        return visitRepository
                .findByPatientIdOrderByVisitDateDesc(patientId);
    }

    @Transactional
    public Visit startVisit(VisitRequest request) {

        Token token = tokenRepository
                .findById(request.getTokenId())
                .orElseThrow(() ->
                        new RuntimeException("Token not found"));

        Doctor doctor = doctorRepository
                .findByIdForUpdate(token.getDoctorId())
                .orElseThrow(() ->
                        new RuntimeException("Doctor not found"));

        entityManager.refresh(token);

        if (!doctor.isActive()) {
            throw new RuntimeException("Doctor is inactive");
        }

        if (!doctor.getClinicId().equals(token.getClinicId())) {
            throw new RuntimeException("Doctor clinic mismatch");
        }

        if (visitRepository.findByTokenId(token.getId()).isPresent()) {
            throw new RuntimeException(
                    "Visit already exists for this token");
        }

        List<Visit> activeVisits = visitRepository
                .findByClinicIdAndDoctorIdAndCompletedAtIsNull(
                        token.getClinicId(),
                        token.getDoctorId());

        if (!activeVisits.isEmpty()) {
            throw new RuntimeException(
                    "Complete the active consultation first");
        }

        if (!"CALLED".equals(token.getStatus())
                && !"IN_PROGRESS".equals(token.getStatus())) {

            throw new RuntimeException(
                    "Token must be CALLED or IN_PROGRESS");
        }

        token.setStatus("IN_PROGRESS");
        tokenRepository.save(token);

        Visit visit = new Visit();

        visit.setClinicId(token.getClinicId());
        visit.setTokenId(token.getId());
        visit.setPatientId(token.getPatientId());
        visit.setDoctorId(token.getDoctorId());
        visit.setVisitDate(LocalDate.now());

        return visitRepository.save(visit);
    }

    @Transactional
    public Visit completeVisit(Long visitId) {

        Visit visit = visitRepository.findById(visitId)
                .orElseThrow(() ->
                        new RuntimeException("Visit not found"));

        doctorRepository.findByIdForUpdate(visit.getDoctorId())
                .orElseThrow(() ->
                        new RuntimeException("Doctor not found"));

        entityManager.refresh(visit);

        if (visit.getCompletedAt() != null) {
            throw new RuntimeException("Visit already completed");
        }

        if (visitNoteRepository.findByVisitId(visitId).isEmpty()) {
            throw new RuntimeException(
                    "Save clinical notes before completing consultation");
        }

        Token token = tokenRepository
                .findById(visit.getTokenId())
                .orElseThrow(() ->
                        new RuntimeException("Token not found"));

        entityManager.refresh(token);

        if (!"IN_PROGRESS".equals(token.getStatus())) {
            throw new RuntimeException(
                    "Token is not IN_PROGRESS");
        }

        prescriptionService.ensureReadyToComplete(visitId);

        visit.setCompletedAt(LocalDateTime.now());

        token.setStatus("COMPLETED");

        tokenRepository.save(token);

        return visitRepository.save(visit);
    }

    public List<Visit> getActiveVisits(
            Long clinicId, Long doctorId) {

        return visitRepository
                .findByClinicIdAndDoctorIdAndCompletedAtIsNull(
                        clinicId, doctorId);
    }
}