package com.clinic.appointment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import com.clinic.dto.TokenRequest;
import com.clinic.entity.*;
import com.clinic.repository.*;
import com.clinic.service.TokenService;

class AppointmentTokenTest {
    private final TokenRepository tokens=mock(TokenRepository.class);
    private final DoctorRepository doctors=mock(DoctorRepository.class);
    private final PatientRepository patients=mock(PatientRepository.class);
    private final ClinicSettingRepository settings=mock(ClinicSettingRepository.class);
    private final TokenService service=new TokenService(tokens,patients,doctors,settings);

    @BeforeEach void prepare() {
        Doctor doctor=new Doctor(); doctor.setClinicId(1L);
        Patient patient=new Patient(); patient.setClinicId(1L);
        when(doctors.findByIdForUpdate(3L)).thenReturn(Optional.of(doctor));
        when(patients.findById(2L)).thenReturn(Optional.of(patient));
    }
    @Test void appointmentJoinsExistingQueueSequence() {
        Token last=new Token(); last.setTokenNumber(7);
        when(tokens.findTopByClinicIdAndDoctorIdAndTokenDateOrderByTokenNumberDesc(1L,3L,LocalDate.now()))
            .thenReturn(Optional.of(last));
        when(tokens.save(any(Token.class))).thenAnswer(call->call.getArgument(0));
        Token result=service.generateAppointmentToken(1L,2L,3L);
        assertEquals(8,result.getTokenNumber());
        assertEquals("APPOINTMENT",result.getSource());
        assertEquals("WAITING",result.getStatus());
        assertEquals(2L,result.getPatientId());
        verify(doctors).findByIdForUpdate(3L);
        verifyNoInteractions(settings);
    }
    @Test void existingActiveTokenPreventsDuplicateCheckIn() {
        when(tokens.existsByClinicIdAndDoctorIdAndPatientIdAndTokenDateAndStatusIn(
            1L,3L,2L,LocalDate.now(),List.of("WAITING","CALLED","IN_PROGRESS"))).thenReturn(true);
        assertThrows(ResponseStatusException.class,()->service.generateAppointmentToken(1L,2L,3L));
        verify(tokens,never()).save(any());
    }
    @Test void publicTokenCreationCannotForgeAppointmentSource() {
        TokenRequest request=new TokenRequest();
        request.setClinicId(1L);request.setPatientId(2L);request.setDoctorId(3L);request.setSource("APPOINTMENT");
        assertThrows(RuntimeException.class,()->service.generateToken(request));
        verify(tokens,never()).save(any());
    }
}
