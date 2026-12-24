package com.dayo.careround.patientservice.services;

import com.dayo.careround.patientservice.controllers.PatientController;
import com.dayo.careround.patientservice.data.models.OutboxEvent;
import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.models.enums.OutboxStatus;
import com.dayo.careround.patientservice.data.models.enums.PatientStatus;
import com.dayo.careround.patientservice.data.repositories.OutboxEventRepository;
import com.dayo.careround.patientservice.data.repositories.PatientRepository;
import com.dayo.careround.patientservice.dto.response.PatientResponse;
import com.dayo.careround.patientservice.exception.PatientNotFoundException;
import com.dayo.careround.patientservice.exception.PatientStateConflictException;
import com.dayo.careround.patientservice.exception.RoundServiceUnavailableException;
import com.dayo.careround.patientservice.grpc.DischargeNoteClient;
import com.dayo.careround.patientservice.grpc.DischargeNoteClient.DischargeNoteCheck;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PatientDischargeServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00.123456Z");
    private static final Instant ADMITTED = Instant.parse("2026-12-20T08:00:00Z");
    private static final UUID WARD = UUID.randomUUID();
    private static final UUID DOCTOR = UUID.randomUUID();
    private static final UUID NOTE = UUID.randomUUID();

    private final PatientRepository patients = mock(PatientRepository.class);
    private final OutboxEventRepository outbox = mock(OutboxEventRepository.class);
    private final DischargeNoteClient notes = mock(DischargeNoteClient.class);
    private PatientDischargeService service;
    private Patient patient;

    @BeforeEach
    void setUp() {
        service = new PatientDischargeService(patients, outbox, notes,
                new TransactionTemplate(mock(PlatformTransactionManager.class)), Clock.fixed(NOW, ZoneOffset.UTC), mock(com.dayo.careround.patientservice.audit.PatientAccess.class));
        patient = new Patient();
        patient.setFirstName("Ada");
        patient.setLastName("Test");
        patient.setPhoneNumber("+2348000000000");
        patient.setEmail("ada@example.test");
        patient.setDateOfBirth(LocalDate.of(1980, 1, 1));
        patient.setWardId(WARD);
        patient.setBedNumber("B4");
        patient.setStatus(PatientStatus.ADMITTED);
        patient.setAdmittedAt(ADMITTED);
        when(patients.findByPublicId(patient.getPublicId())).thenReturn(Optional.of(patient));
        when(patients.findForUpdateByPublicId(patient.getPublicId())).thenReturn(Optional.of(patient));
    }

    private void noteCommittedAt(Instant at) {
        when(notes.check(patient.getPublicId(), ADMITTED)).thenReturn(new DischargeNoteCheck(false, Optional.of(NOTE), at));
    }

    private PatientResponse discharge() {
        return service.discharge(patient.getPublicId(), DOCTOR, WARD);
    }

    private void assertUnchanged() {
        assertThat(patient.getStatus()).isEqualTo(PatientStatus.ADMITTED);
        assertThat(patient.getWardId()).isEqualTo(WARD);
        assertThat(patient.getBedNumber()).isEqualTo("B4");
        assertThat(patient.getDischargedAt()).isNull();
        verify(patients, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test
    void withACommittedDischargeNoteTheDoctorOfTheWardDischargesAndReleasesTheBed() throws Exception {
        noteCommittedAt(ADMITTED.plusSeconds(3600));

        PatientResponse r = discharge();

        Instant at = NOW.truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        assertThat(r.status()).isEqualTo(PatientStatus.DISCHARGED);
        assertThat(r.wardId()).isNull();
        assertThat(r.bedNumber()).isNull();
        assertThat(r.dischargedFromWardId()).isEqualTo(WARD);
        assertThat(r.dischargedAt()).isEqualTo(at);
        assertThat(r.dischargedBy()).isEqualTo(DOCTOR);
        assertThat(r.dischargeNoteId()).isEqualTo(NOTE);
        verify(patients).save(patient);

        ArgumentCaptor<OutboxEvent> event = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outbox).save(event.capture());
        OutboxEvent e = event.getValue();
        assertThat(e.getEventType()).isEqualTo("PATIENT_DISCHARGED");
        assertThat(e.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(e.getIdempotencyKey()).isEqualTo("patient-discharged:" + patient.getPublicId() + ":" + at);
        JsonNode p = new ObjectMapper().readTree(e.getPayload());
        assertThat(p.get("schemaVersion").asInt()).isEqualTo(1);
        assertThat(p.get("patientPublicId").asText()).isEqualTo(patient.getPublicId().toString());
        assertThat(p.get("wardId").asText()).isEqualTo(WARD.toString());
        assertThat(p.get("dischargedAt").asText()).isEqualTo(at.toString());
        assertThat(p.get("dischargedBy").asText()).isEqualTo(DOCTOR.toString());
        assertThat(p.get("dischargeNoteId").asText()).isEqualTo(NOTE.toString());
        assertThat(p.size()).isEqualTo(6);
        assertThat(e.getPayload()).doesNotContain("Ada", "Test", "+234", "example.test", "B4");
    }

    @Test
    void withoutACommittedDischargeNoteItIs409AndNothingChanges() {
        when(notes.check(patient.getPublicId(), ADMITTED)).thenReturn(new DischargeNoteCheck(false, Optional.empty(), null));

        assertThatThrownBy(this::discharge).isInstanceOf(PatientStateConflictException.class)
                .hasMessageContaining("No committed discharge note");
        assertUnchanged();
    }

    @Test
    void theGateAsksForNotesSinceTheCurrentAdmission() {
        noteCommittedAt(ADMITTED.plusSeconds(1));
        discharge();
        verify(notes).check(patient.getPublicId(), ADMITTED);
    }

    @Test
    void aNoteCommittedBeforeTheCurrentAdmissionIsRefused() {
        noteCommittedAt(ADMITTED.minusSeconds(1));

        assertThatThrownBy(this::discharge).isInstanceOf(PatientStateConflictException.class)
                .hasMessageContaining("predates");
        assertUnchanged();
    }

    @Test
    void duringAnActiveEmergencyItIs409EvenWithANote() {
        when(notes.check(patient.getPublicId(), ADMITTED)).thenReturn(new DischargeNoteCheck(true, Optional.of(NOTE), ADMITTED.plusSeconds(5)));

        assertThatThrownBy(this::discharge).isInstanceOf(PatientStateConflictException.class)
                .hasMessageContaining("emergency");
        assertUnchanged();
    }

    @Test
    void whenRoundServiceCannotBeAskedItFailsClosedAndNothingChanges() {
        when(notes.check(any(), any())).thenThrow(new RoundServiceUnavailableException("down"));

        assertThatThrownBy(this::discharge).isInstanceOf(RoundServiceUnavailableException.class);
        assertUnchanged();
    }

    @Test
    void anAlreadyDischargedPatientReturnsTheStoredResultWithoutANewEvent() {
        noteCommittedAt(ADMITTED.plusSeconds(10));
        PatientResponse first = discharge();
        reset(outbox, notes);

        PatientResponse again = discharge();

        assertThat(again).isEqualTo(first);
        verifyNoInteractions(outbox, notes);
    }

    @Test
    void whenAConcurrentCallDischargedFirstTheLockedRowWinsAndNoSecondEventIsWritten() {
        noteCommittedAt(ADMITTED.plusSeconds(10));
        Patient locked = new Patient();
        locked.setStatus(PatientStatus.DISCHARGED);
        locked.setDateOfBirth(LocalDate.of(1980, 1, 1));
        locked.setDischargedFromWardId(WARD);
        when(patients.findForUpdateByPublicId(patient.getPublicId())).thenReturn(Optional.of(locked));

        PatientResponse r = discharge();

        assertThat(r.status()).isEqualTo(PatientStatus.DISCHARGED);
        verify(patients, never()).save(any());
        verifyNoInteractions(outbox);
    }

    @Test
    void aDoctorOfAnotherWardIsRefusedBeforeRoundServiceIsAsked() {
        assertThatThrownBy(() -> service.discharge(patient.getPublicId(), DOCTOR, UUID.randomUUID()))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(notes);
        assertUnchanged();
    }

    @Test
    void aDoctorWithNoWardIsRefused() {
        assertThatThrownBy(() -> service.discharge(patient.getPublicId(), DOCTOR, null)).isInstanceOf(AccessDeniedException.class);
        assertUnchanged();
    }

    @Test
    void aDoctorOfAnotherWardCannotReadTheStoredResultEither() {
        noteCommittedAt(ADMITTED.plusSeconds(10));
        discharge();

        assertThatThrownBy(() -> service.discharge(patient.getPublicId(), DOCTOR, UUID.randomUUID()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void aTransferredPatientIs409() {
        patient.setStatus(PatientStatus.TRANSFERRED);
        assertThatThrownBy(this::discharge).isInstanceOf(PatientStateConflictException.class);
        verifyNoInteractions(notes, outbox);
    }

    @Test
    void anUnknownPatientIs404() {
        assertThatThrownBy(() -> service.discharge(UUID.randomUUID(), DOCTOR, WARD)).isInstanceOf(PatientNotFoundException.class);
    }

    @Test
    void aPatientCreatedBeforePhase10cHasNoLowerBound() {
        patient.setAdmittedAt(null);
        when(notes.check(patient.getPublicId(), null)).thenReturn(new DischargeNoteCheck(false, Optional.of(NOTE), Instant.EPOCH));

        assertThat(discharge().status()).isEqualTo(PatientStatus.DISCHARGED);
    }

    @Test
    void onlyDoctorsMayCallTheEndpoint() throws Exception {
        PreAuthorize rule = PatientController.class.getMethod("discharge", UUID.class,
                com.dayo.careround.patientservice.security.CareRoundPrincipal.class).getAnnotation(PreAuthorize.class);
        assertThat(rule.value()).isEqualTo("hasRole('DOCTOR')");
    }
}
