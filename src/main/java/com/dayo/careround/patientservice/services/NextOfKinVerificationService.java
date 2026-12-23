package com.dayo.careround.patientservice.services;

import com.dayo.careround.patientservice.data.models.NextOfKin;
import com.dayo.careround.patientservice.data.models.OutboxEvent;
import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.models.enums.OutboxStatus;
import com.dayo.careround.patientservice.data.repositories.NextOfKinRepository;
import com.dayo.careround.patientservice.data.repositories.OutboxEventRepository;
import com.dayo.careround.patientservice.data.repositories.PatientRepository;
import com.dayo.careround.patientservice.dto.response.NextOfKinResponse;
import com.dayo.careround.patientservice.dto.response.VerificationRequestedResponse;
import com.dayo.careround.patientservice.exception.BadRequestException;
import com.dayo.careround.patientservice.exception.NextOfKinNotFoundException;
import com.dayo.careround.patientservice.exception.PatientNotFoundException;
import com.dayo.careround.patientservice.exception.VerificationConflictException;
import com.dayo.careround.patientservice.exception.VerificationLimitException;
import com.dayo.careround.patientservice.utils.PatientMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Consent and phone verification of a next of kin. Only a contact who consented and confirmed the code sent to their
 * phone is ever notified (see PatientCensusGrpcService). The event carries ids; the code waits in Redis and is stored
 * here only as a hash.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NextOfKinVerificationService {

    public static final String EVENT_TYPE = "NOK_VERIFICATION_REQUESTED";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration DAY = Duration.ofDays(1);

    private final NextOfKinRepository nextOfKinRepository;
    private final PatientRepository patientRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final VerificationCodeStore codeStore;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Value("${app.nok.verification.ttl:10m}")
    private Duration ttl = Duration.ofMinutes(10);
    @Value("${app.nok.verification.max-attempts:5}")
    private int maxAttempts = 5;
    @Value("${app.nok.verification.resend-after:1m}")
    private Duration resendAfter = Duration.ofMinutes(1);
    @Value("${app.nok.verification.max-per-day:5}")
    private int maxPerDay = 5;
    @Value("${app.nok.verification.max-per-phone-per-day:10}")
    private int maxPerPhonePerDay = 10;

    public NextOfKinResponse recordConsent(UUID patientPublicId, UUID nextOfKinId, boolean given, UUID staffId) {
        UUID patientId = patientId(patientPublicId);
        return transactionTemplate.execute(tx -> {
            NextOfKin kin = lock(nextOfKinId, patientId);
            kin.setConsentGiven(given);
            kin.setConsentAt(clock.instant());
            kin.setConsentRecordedBy(staffId);
            if (!given) {
                kin.clearVerification(); // a code still on its way must not work, or be sent
            }
            nextOfKinRepository.save(kin);
            log.info("AUDIT consent of next of kin {} recorded as {} by {}", nextOfKinId, given, staffId);
            return PatientMapper.toNextOfKinResponse(kin);
        });
    }

    public VerificationRequestedResponse request(UUID patientPublicId, UUID nextOfKinId, UUID staffId) {
        UUID patientId = patientId(patientPublicId);
        // Read outside the transaction, before the row is locked. A contact's phone number never changes.
        String phone = nextOfKinRepository.findById(nextOfKinId).filter(k -> patientId.equals(k.getPatientId())).map(NextOfKin::getPhone)
                .orElseThrow(() -> new NextOfKinNotFoundException("No next-of-kin with that id for this patient"));
        if (!phone.matches("\\+[1-9][0-9]{7,14}")) {
            throw new VerificationConflictException("This phone number is not in international format: remove the contact and add it again");
        }
        if (codeStore.sentTo(phone) >= maxPerPhonePerDay) {
            throw new VerificationLimitException("Too many codes were sent to this phone number today");
        }
        UUID verificationId = UUID.randomUUID();
        String code = String.format("%06d", random.nextInt(1_000_000));
        String hash = encoder.encode(code);
        // Before the transaction: Redis is never called while the row is locked. Nothing refers to this entry until
        // the transaction commits, and a refusal removes it.
        codeStore.put(verificationId, code, ttl);
        try {
            VerificationRequestedResponse opened = transactionTemplate.execute(
                    tx -> open(nextOfKinId, patientId, patientPublicId, verificationId, hash, staffId));
            codeStore.countSentTo(phone);
            return opened;
        } catch (RuntimeException e) {
            codeStore.remove(verificationId);
            throw e;
        }
    }

    private VerificationRequestedResponse open(UUID nextOfKinId, UUID patientId, UUID patientPublicId, UUID verificationId,
                                               String hash, UUID staffId) {
        NextOfKin kin = lock(nextOfKinId, patientId);
        Instant now = clock.instant();
        if (!kin.hasConsented()) {
            throw new VerificationConflictException("Record the contact's consent before verifying the phone number");
        }
        if (kin.getPhoneVerifiedAt() != null) {
            throw new VerificationConflictException("This phone number is already verified");
        }
        if (kin.getVerificationSentAt() != null && now.isBefore(kin.getVerificationSentAt().plus(resendAfter))) {
            throw new VerificationLimitException("A code was sent moments ago, please wait before asking for another");
        }
        if (kin.getVerificationDayStart() == null || !now.isBefore(kin.getVerificationDayStart().plus(DAY))) {
            kin.setVerificationDayStart(now);
            kin.setVerificationsInDay(0);
        }
        if (kin.getVerificationsInDay() >= maxPerDay) {
            throw new VerificationLimitException("Too many codes were sent to this contact today");
        }
        kin.setVerificationsInDay(kin.getVerificationsInDay() + 1);
        kin.setVerificationId(verificationId);
        kin.setVerificationCodeHash(hash);
        kin.setVerificationSentAt(now);
        kin.setVerificationExpiresAt(now.plus(ttl));
        kin.setVerificationAttempts(0);
        nextOfKinRepository.save(kin);
        outboxEventRepository.save(event(patientPublicId, nextOfKinId, verificationId, now));
        log.info("AUDIT verification {} of next of kin {} requested by {}", verificationId, nextOfKinId, staffId);
        return new VerificationRequestedResponse(nextOfKinId, kin.getVerificationExpiresAt());
    }

    private record Outcome(NextOfKinResponse contact, UUID usedVerification, int triesLeft) {}

    public NextOfKinResponse confirm(UUID patientPublicId, UUID nextOfKinId, String code, UUID staffId) {
        UUID patientId = patientId(patientPublicId);
        Outcome outcome = transactionTemplate.execute(tx -> {
            NextOfKin kin = lock(nextOfKinId, patientId);
            if (kin.getVerificationCodeHash() == null) {
                throw new VerificationConflictException("There is no open verification for this contact: request a code first");
            }
            if (!clock.instant().isBefore(kin.getVerificationExpiresAt())) {
                throw new VerificationConflictException("The code has expired: request a new one");
            }
            if (kin.getVerificationAttempts() >= maxAttempts) {
                throw new VerificationConflictException("Too many wrong codes: request a new one");
            }
            if (!encoder.matches(code, kin.getVerificationCodeHash())) {
                kin.setVerificationAttempts(kin.getVerificationAttempts() + 1);
                nextOfKinRepository.save(kin);
                return new Outcome(null, null, maxAttempts - kin.getVerificationAttempts());
            }
            UUID used = kin.getVerificationId();
            kin.setPhoneVerifiedAt(clock.instant());
            kin.clearVerification();
            nextOfKinRepository.save(kin);
            log.info("AUDIT phone of next of kin {} verified, code entered by {}", nextOfKinId, staffId);
            return new Outcome(PatientMapper.toNextOfKinResponse(kin), used, 0);
        });
        // Thrown only now: inside the transaction it would roll the counted attempt back and allow endless guessing.
        if (outcome.contact() == null) {
            throw new BadRequestException("Wrong code, " + outcome.triesLeft() + " tries left");
        }
        codeStore.remove(outcome.usedVerification());
        return outcome.contact();
    }

    // Ids and times only: no phone number, name or code.
    static OutboxEvent event(UUID patientPublicId, UUID nextOfKinId, UUID verificationId, Instant now) {
        OutboxEvent event = new OutboxEvent();
        event.setIdempotencyKey("nok-verification:" + verificationId);
        event.setEventType(EVENT_TYPE);
        event.setStatus(OutboxStatus.PENDING);
        try {
            event.setPayload(JSON.writeValueAsString(Map.of("schemaVersion", 1, "patientPublicId", patientPublicId.toString(),
                    "nextOfKinId", nextOfKinId.toString(), "verificationId", verificationId.toString(), "requestedAt", now.toString())));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise " + EVENT_TYPE, e);
        }
        event.setNextRetryAt(now);
        return event;
    }

    private UUID patientId(UUID patientPublicId) {
        return patientRepository.findByPublicId(patientPublicId).map(Patient::getId)
                .orElseThrow(() -> new PatientNotFoundException("No patient with that public id"));
    }

    private NextOfKin lock(UUID nextOfKinId, UUID patientId) {
        return nextOfKinRepository.findForUpdate(nextOfKinId, patientId)
                .orElseThrow(() -> new NextOfKinNotFoundException("No next-of-kin with that id for this patient"));
    }
}
