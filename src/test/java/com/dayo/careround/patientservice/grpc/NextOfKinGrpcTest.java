package com.dayo.careround.patientservice.grpc;

import com.dayo.careround.patientservice.data.models.enums.ConsentStatus;
import com.dayo.careround.patientservice.data.models.NextOfKin;
import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.repositories.NextOfKinRepository;
import com.dayo.careround.patientservice.data.repositories.PatientRepository;
import com.dayo.careround.patientservice.services.VerificationCodeStore;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
class NextOfKinGrpcTest {

    private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");

    private final PatientRepository patients = mock(PatientRepository.class);
    private final NextOfKinRepository kins = mock(NextOfKinRepository.class);
    private final VerificationCodeStore codes = mock(VerificationCodeStore.class);
    private final PatientCensusGrpcService service = new PatientCensusGrpcService(patients, kins, codes, Clock.fixed(NOW, ZoneOffset.UTC));
    private final Patient patient = new Patient();

    private static NextOfKin kin(String phone, ConsentStatus status, boolean revoked) {
        NextOfKin k = new NextOfKin();
        k.setFirstName("A");
        k.setLastName("B");
        k.setPhone(phone);
        k.setConsentStatus(status);
        k.setVerifiedAt(status == ConsentStatus.VERIFIED ? NOW : null);
        k.setRevokedAt(revoked ? NOW : null);
        return k;
    }

    private NextOfKinResponse primary(NextOfKin... all) {
        when(patients.findByPublicId(patient.getPublicId())).thenReturn(Optional.of(patient));
        when(kins.findByPatientIdOrderByPriorityOrderAsc(any())).thenReturn(List.of(all));
        StreamObserver<NextOfKinResponse> observer = mock(StreamObserver.class);
        service.getPrimaryNextOfKin(NextOfKinRequest.newBuilder().setPatientId(patient.getPublicId().toString()).build(), observer);
        ArgumentCaptor<NextOfKinResponse> reply = ArgumentCaptor.forClass(NextOfKinResponse.class);
        verify(observer).onNext(reply.capture());
        return reply.getValue();
    }

    @Test
    void theFirstVerifiedContactWhoHasNotRevokedIsReturned() {
        assertThat(primary(kin("+1", null, false), kin("+2", ConsentStatus.PENDING, false), kin("+3", ConsentStatus.VERIFIED, true), kin("+4", ConsentStatus.VERIFIED, false)).getPhone()).isEqualTo("+4");
        assertThat(primary(kin("+4", ConsentStatus.VERIFIED, false)).getVerified()).isTrue(); // notification-service sends nothing without it
    }

    @Test
    void nobodyElsesDetailsAreReturned() {
        NextOfKinResponse reply = primary(kin("+1", ConsentStatus.PENDING, false), kin("+2", ConsentStatus.REVOKED, true));
        assertThat(reply.getFound()).isFalse();
        assertThat(reply.getVerified()).isFalse();
        assertThat(reply.getReason()).isEqualTo("NONE_VERIFIED");
        assertThat(reply.getPhone() + reply.getFirstName() + reply.getLastName()).isEmpty();
        assertThat(primary().getReason()).isEqualTo("NONE_RECORDED");
    }

    private NextOfKinVerificationResponse verification(Instant expires) {
        UUID id = UUID.randomUUID();
        NextOfKin k = kin("+4", null, false);
        k.setVerificationExpiresAt(expires);
        when(kins.findByVerificationId(id)).thenReturn(Optional.of(k));
        when(codes.get(id)).thenReturn(Optional.of("012345"));
        StreamObserver<NextOfKinVerificationResponse> observer = mock(StreamObserver.class);
        service.getNextOfKinVerification(NextOfKinVerificationRequest.newBuilder().setVerificationId(id.toString()).build(), observer);
        ArgumentCaptor<NextOfKinVerificationResponse> reply = ArgumentCaptor.forClass(NextOfKinVerificationResponse.class);
        verify(observer).onNext(reply.capture());
        return reply.getValue();
    }

    @Test
    void aCodeIsHandedOutOnlyWhileItIsOpen() {
        assertThat(verification(NOW.plusSeconds(60)).getCode()).isEqualTo("012345");
        assertThat(verification(NOW).getFound()).isFalse();
    }
}
