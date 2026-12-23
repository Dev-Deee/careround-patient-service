package com.dayo.careround.patientservice.grpc;

import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.models.enums.PatientStatus;
import com.dayo.careround.patientservice.data.repositories.NextOfKinRepository;
import com.dayo.careround.patientservice.data.repositories.PatientRepository;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PatientCensusGrpcServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    void aDischargedPatientWithNoWardStillExistsWithAnEmptyWard() {
        PatientRepository patients = mock(PatientRepository.class);
        Patient p = new Patient();
        p.setStatus(PatientStatus.DISCHARGED);
        p.setDischargedFromWardId(UUID.randomUUID());
        when(patients.findByPublicId(p.getPublicId())).thenReturn(Optional.of(p));
        StreamObserver<PatientExistsResponse> observer = mock(StreamObserver.class);

        new PatientCensusGrpcService(patients, mock(NextOfKinRepository.class), mock(com.dayo.careround.patientservice.services.VerificationCodeStore.class), java.time.Clock.systemUTC())
                .patientExists(PatientExistsRequest.newBuilder().setPatientId(p.getPublicId().toString()).build(), observer);

        ArgumentCaptor<PatientExistsResponse> reply = ArgumentCaptor.forClass(PatientExistsResponse.class);
        verify(observer).onNext(reply.capture());
        verify(observer).onCompleted();
        assertThat(reply.getValue().getExists()).isTrue();
        assertThat(reply.getValue().getWardId()).isEmpty();
        assertThat(reply.getValue().getStatus()).isEqualTo("DISCHARGED");
    }
}
