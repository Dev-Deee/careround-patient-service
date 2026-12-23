package com.dayo.careround.patientservice.grpc;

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

    private static NextOfKin kin(String phone, Boolean consent, boolean verified) {
        NextOfKin k = new NextOfKin();
        k.setFirstName("A");
        k.setLastName("B");
        k.setPhone(phone);
        k.setConsentGiven(consent);
        k.setPhoneVerifiedAt(verified ? NOW : null);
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
    void theFirstContactWhoConsentedAndVerifiedIsReturned() {
        assertThat(primary(kin("+1", null, true), kin("+2", true, false), kin("+3", false, true), kin("+4", true, true)).getPhone()).isEqualTo("+4");
    }

    @Test
    void nobodyElsesDetailsAreReturned() {
        NextOfKinResponse reply = primary(kin("+1", true, false), kin("+2", false, true));
        assertThat(reply.getFound()).isFalse();
        assertThat(reply.getReason()).isEqualTo("NONE_VERIFIED");
        assertThat(reply.getPhone() + reply.getFirstName() + reply.getLastName()).isEmpty();
        assertThat(primary().getReason()).isEqualTo("NONE_RECORDED");
    }

    private NextOfKinVerificationResponse verification(Boolean consent, Instant expires) {
        UUID id = UUID.randomUUID();
        NextOfKin k = kin("+4", consent, false);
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
    void aCodeIsHandedOutOnlyWhileItIsOpenAndConsentStands() {
        assertThat(verification(true, NOW.plusSeconds(60)).getCode()).isEqualTo("012345");
        assertThat(verification(true, NOW).getFound()).isFalse();
        assertThat(verification(false, NOW.plusSeconds(60)).getCode()).isEmpty();
    }
}
