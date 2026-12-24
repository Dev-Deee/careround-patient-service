package com.dayo.careround.patientservice.services;

import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.models.enums.PatientStatus;
import com.dayo.careround.patientservice.data.repositories.PatientRepository;
import com.dayo.careround.patientservice.dto.request.UpdatePatientStatusRequest;
import com.dayo.careround.patientservice.exception.PatientStateConflictException;
import com.dayo.careround.patientservice.grpc.WardVerificationClient;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

// PATCH /status must not bypass the discharge gate (FR-4.1).
class PatientStatusUpdateTest {

    private final PatientRepository patients = mock(PatientRepository.class);
    private final PatientService service = new PatientService(patients, mock(WardVerificationClient.class), mock(com.dayo.careround.patientservice.audit.PatientAccess.class));

    private Patient patient(PatientStatus status) {
        Patient p = new Patient();
        p.setStatus(status);
        p.setDateOfBirth(LocalDate.of(1990, 1, 1));
        when(patients.findByPublicId(p.getPublicId())).thenReturn(Optional.of(p));
        when(patients.findForUpdateByPublicId(p.getPublicId())).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    void settingDischargedIsRefused() {
        Patient p = patient(PatientStatus.ADMITTED);
        assertThatThrownBy(() -> service.updateStatus(p.getPublicId(), new UpdatePatientStatusRequest(PatientStatus.DISCHARGED)))
                .isInstanceOf(PatientStateConflictException.class).hasMessageContaining("/discharge");
        assertThat(p.getStatus()).isEqualTo(PatientStatus.ADMITTED);
        verify(patients, never()).save(any());
    }

    @Test
    void aDischargedPatientsStatusIsFinal() {
        Patient p = patient(PatientStatus.DISCHARGED);
        assertThatThrownBy(() -> service.updateStatus(p.getPublicId(), new UpdatePatientStatusRequest(PatientStatus.ADMITTED)))
                .isInstanceOf(PatientStateConflictException.class);
        verify(patients, never()).save(any());
    }

    @Test
    void otherChangesStillWork() {
        Patient p = patient(PatientStatus.ADMITTED);
        assertThat(service.updateStatus(p.getPublicId(), new UpdatePatientStatusRequest(PatientStatus.TRANSFERRED)).status())
                .isEqualTo(PatientStatus.TRANSFERRED);
        verify(patients).findForUpdateByPublicId(p.getPublicId()); // locked like a discharge, no lost update
    }

    @Test
    void aPatientCannotBeCreatedDischarged() {
        WardVerificationClient wards = mock(WardVerificationClient.class);
        PatientService svc = new PatientService(patients, wards, mock(com.dayo.careround.patientservice.audit.PatientAccess.class));
        var request = new com.dayo.careround.patientservice.dto.request.CreatePatientRequest("A", "B", null, null,
                java.util.UUID.randomUUID(), "B1", null, LocalDate.of(1990, 1, 1), PatientStatus.DISCHARGED);
        assertThatThrownBy(() -> svc.create(request)).isInstanceOf(com.dayo.careround.patientservice.exception.BadRequestException.class);
        verifyNoInteractions(wards);
        verify(patients, never()).save(any());
    }
}
