package com.dayo.careround.patientservice.services;

import com.dayo.careround.patientservice.data.models.NextOfKin;
import com.dayo.careround.patientservice.data.models.OutboxEvent;
import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.repositories.NextOfKinRepository;
import com.dayo.careround.patientservice.data.repositories.OutboxEventRepository;
import com.dayo.careround.patientservice.data.repositories.PatientRepository;
import com.dayo.careround.patientservice.exception.BadRequestException;
import com.dayo.careround.patientservice.exception.CodeStoreUnavailableException;
import com.dayo.careround.patientservice.exception.VerificationConflictException;
import com.dayo.careround.patientservice.exception.VerificationLimitException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class NextOfKinVerificationServiceTest {

    private static final UUID STAFF = UUID.randomUUID();
    private static final String PHONE = "+2348031234567";

    private final NextOfKinRepository kins = mock(NextOfKinRepository.class);
    private final PatientRepository patients = mock(PatientRepository.class);
    private final OutboxEventRepository outbox = mock(OutboxEventRepository.class);
    private final VerificationCodeStore codes = mock(VerificationCodeStore.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final Clock clock = mock(Clock.class);
    private final NextOfKinVerificationService service = new NextOfKinVerificationService(kins, patients, outbox, codes,
            new TransactionTemplate(transactions), clock);
    private final Patient patient = new Patient();
    private final NextOfKin kin = new NextOfKin();
    private Instant now = Instant.parse("2026-12-23T10:00:00Z");

    @BeforeEach
    void setUp() {
        patient.setId(UUID.randomUUID());
        kin.setId(UUID.randomUUID());
        kin.setPatientId(patient.getId());
        kin.setPhone(PHONE);
        kin.setConsentGiven(true);
        when(codes.reserve(any(), anyInt())).thenReturn(true);
        when(clock.instant()).thenAnswer(i -> now);
        when(patients.findByPublicId(patient.getPublicId())).thenReturn(Optional.of(patient));
        when(kins.findById(kin.getId())).thenReturn(Optional.of(kin));
        when(kins.findForUpdate(kin.getId(), patient.getId())).thenReturn(Optional.of(kin));
    }

    private String requestCode() {
        service.request(patient.getPublicId(), kin.getId(), STAFF);
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(codes, atLeastOnce()).put(any(), code.capture(), eq(Duration.ofMinutes(10)));
        return code.getValue();
    }

    private void confirm(String code) {
        service.confirm(patient.getPublicId(), kin.getId(), code, STAFF);
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    @Test
    void theRightCodeVerifiesThePhoneOnce() {
        String code = requestCode();
        UUID verification = kin.getVerificationId();
        assertThat(code).matches("[0-9]{6}");
        confirm(code);
        assertThat(kin.mayBeNotified()).isTrue();
        verify(codes).remove(verification);
        assertThatThrownBy(() -> confirm(code)).isInstanceOf(VerificationConflictException.class);
    }

    @Test
    void onlyAHashIsStoredAndTheEventHoldsNeitherCodeNorPhone() {
        String code = requestCode();
        ArgumentCaptor<OutboxEvent> event = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outbox).save(event.capture());
        assertThat(kin.getVerificationCodeHash()).startsWith("$2").doesNotContain(code);
        assertThat(event.getValue().getPayload()).contains(kin.getVerificationId().toString()).doesNotContain(PHONE)
                .doesNotContain("\"" + code + "\"").doesNotContain("code");
        assertThat(kin.toString()).doesNotContain(kin.getVerificationCodeHash());
    }

    @Test
    void fiveWrongCodesCloseTheVerificationAndEachOneIsCommitted() {
        String code = requestCode();
        clearInvocations(transactions);
        for (int i = 0; i < 5; i++) assertThatThrownBy(() -> confirm(wrong(code))).isInstanceOf(BadRequestException.class);
        verify(transactions, times(5)).commit(any());
        verify(transactions, never()).rollback(any());
        assertThatThrownBy(() -> confirm(code)).isInstanceOf(VerificationConflictException.class).hasMessageContaining("Too many");
        assertThat(kin.getPhoneVerifiedAt()).isNull();
    }

    @Test
    void aCodeExpiresAfterTenMinutes() {
        String code = requestCode();
        now = now.plus(Duration.ofMinutes(10));
        assertThatThrownBy(() -> confirm(code)).isInstanceOf(VerificationConflictException.class).hasMessageContaining("expired");
    }

    @Test
    void noCodeWithoutConsentOrForAVerifiedPhone() {
        kin.setConsentGiven(null);
        assertThatThrownBy(this::requestCode).isInstanceOf(VerificationConflictException.class);
        kin.setConsentGiven(true);
        kin.setPhoneVerifiedAt(now);
        assertThatThrownBy(this::requestCode).isInstanceOf(VerificationConflictException.class);
        verify(codes, times(2)).remove(any()); // nothing is left waiting in Redis
        verifyNoInteractions(outbox);
    }

    @Test
    void oneCodeAMinuteAndFiveADay() {
        for (int i = 0; i < 5; i++) {
            requestCode();
            assertThatThrownBy(this::requestCode).isInstanceOf(VerificationLimitException.class).hasMessageContaining("moments ago");
            now = now.plus(Duration.ofMinutes(1));
        }
        assertThatThrownBy(this::requestCode).isInstanceOf(VerificationLimitException.class).hasMessageContaining("today");
        now = now.plus(Duration.ofDays(1));
        requestCode();
    }

    @Test
    void withdrawingConsentVoidsTheOpenCodeAndStopsMessages() {
        String code = requestCode();
        service.recordConsent(patient.getPublicId(), kin.getId(), false, STAFF);
        assertThat(kin.getVerificationId()).isNull();
        assertThatThrownBy(() -> confirm(code)).isInstanceOf(VerificationConflictException.class);
        kin.setPhoneVerifiedAt(now);
        assertThat(kin.mayBeNotified()).isFalse();
    }

    @Test
    void theCodeIsStoredBeforeTheTransactionAndNothingChangesWhenRedisIsDown() {
        requestCode();
        InOrder order = inOrder(codes, transactions);
        order.verify(codes).put(any(), any(), any());
        order.verify(transactions).getTransaction(any());

        clearInvocations(transactions, outbox);
        now = now.plus(Duration.ofMinutes(2));
        doThrow(new CodeStoreUnavailableException("down")).when(codes).put(any(), any(), any());
        assertThatThrownBy(() -> service.request(patient.getPublicId(), kin.getId(), STAFF)).isInstanceOf(CodeStoreUnavailableException.class);
        verifyNoInteractions(transactions, outbox);
    }

    @Test
    void thePerNumberLimitOutlivesTheContactAndOnlySentCodesCount() {
        requestCode();
        verify(codes).reserve(PHONE, 10);
        verify(codes, never()).release(any());
        assertThatThrownBy(this::requestCode).isInstanceOf(VerificationLimitException.class);
        verify(codes, times(1)).release(PHONE);
        now = now.plus(Duration.ofMinutes(5));
        when(codes.reserve(PHONE, 10)).thenReturn(false);
        assertThatThrownBy(this::requestCode).isInstanceOf(VerificationLimitException.class).hasMessageContaining("phone number");
    }

    @Test
    void noCodeGoesToANumberFromBeforeTheFormatRule() {
        kin.setPhone("0803 123");
        assertThatThrownBy(this::requestCode).isInstanceOf(VerificationConflictException.class);
        verify(codes, never()).put(any(), any(), any());
    }
}
