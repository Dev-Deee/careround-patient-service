package com.dayo.careround.patientservice.services;

import com.dayo.careround.patientservice.data.models.OutboxEvent;
import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.models.enums.OutboxStatus;
import com.dayo.careround.patientservice.data.models.enums.PatientStatus;
import com.dayo.careround.patientservice.data.repositories.OutboxEventRepository;
import com.dayo.careround.patientservice.data.repositories.PatientRepository;
import com.dayo.careround.patientservice.dto.response.PatientResponse;
import com.dayo.careround.patientservice.exception.PatientNotFoundException;
import com.dayo.careround.patientservice.exception.PatientStateConflictException;
import com.dayo.careround.patientservice.grpc.DischargeNoteClient;
import com.dayo.careround.patientservice.grpc.DischargeNoteClient.DischargeNoteCheck;
import com.dayo.careround.patientservice.utils.PatientMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Discharge (FR-4.1). Fails closed: the patient is discharged only when round-service confirms a COMMITTED DISCHARGE
 * note for this patient committed since the current admission began, and no emergency is active. If round-service
 * cannot be asked, nothing changes (503). Status, bed release and the PATIENT_DISCHARGED outbox row commit together.
 * A repeat call on a discharged patient returns the stored result and writes nothing.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PatientDischargeService {

    public static final String EVENT_TYPE = "PATIENT_DISCHARGED";
    public static final int SCHEMA_VERSION = 1;

    private static final ObjectMapper JSON = new ObjectMapper();

    private final PatientRepository patientRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final DischargeNoteClient dischargeNoteClient;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public PatientResponse discharge(UUID patientPublicId, UUID doctorId, UUID doctorWardId) {
        Patient patient = find(patientPublicId);
        if (patient.getStatus() == PatientStatus.DISCHARGED) {
            requireWardDoctor(doctorWardId, wardOf(patient));
            return PatientMapper.toPatientResponse(patient); // idempotent: the stored result, no new event
        }
        requireWardDoctor(doctorWardId, patient.getWardId());
        requireAdmitted(patient);

        // Outside the transaction: no row lock is held while round-service is asked. Throws 503 if it cannot answer.
        DischargeNoteCheck check = dischargeNoteClient.check(patientPublicId, patient.getAdmittedAt());
        if (check.activeEmergency()) {
            throw new PatientStateConflictException("The patient has an active emergency: resolve it before discharge");
        }
        UUID noteId = check.noteId().orElseThrow(() -> new PatientStateConflictException(
                "No committed discharge note for this patient's current admission: a doctor must commit one first"));
        if (patient.getAdmittedAt() != null && check.committedAt().isBefore(patient.getAdmittedAt())) {
            throw new PatientStateConflictException("The discharge note predates the current admission");
        }

        return transactionTemplate.execute(tx -> commit(patientPublicId, doctorId, doctorWardId, noteId));
    }

    private PatientResponse commit(UUID patientPublicId, UUID doctorId, UUID doctorWardId, UUID noteId) {
        Patient patient = patientRepository.findForUpdateByPublicId(patientPublicId)
                .orElseThrow(() -> new PatientNotFoundException("No patient with that public id"));
        if (patient.getStatus() == PatientStatus.DISCHARGED) {
            return PatientMapper.toPatientResponse(patient); // a concurrent call discharged first
        }
        requireWardDoctor(doctorWardId, patient.getWardId()); // the patient may have moved ward meanwhile
        requireAdmitted(patient);

        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        UUID wardId = patient.getWardId();
        patient.setStatus(PatientStatus.DISCHARGED);
        patient.setDischargedAt(now);
        patient.setDischargedBy(doctorId);
        patient.setDischargedFromWardId(wardId);
        patient.setDischargeNoteId(noteId);
        patient.setWardId(null);     // bed released
        patient.setBedNumber(null);
        patientRepository.save(patient);
        outboxEventRepository.save(dischargedEvent(patient));
        log.info("AUDIT patient {} discharged from ward {} by {} (note {})", patientPublicId, wardId, doctorId, noteId);
        return PatientMapper.toPatientResponse(patient);
    }

    // Ids and times only: no names, contact details or clinical content (CareQueue's DischargeFollowUp reuses it).
    static OutboxEvent dischargedEvent(Patient patient) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", SCHEMA_VERSION);
        payload.put("patientPublicId", patient.getPublicId().toString());
        payload.put("wardId", patient.getDischargedFromWardId().toString());
        payload.put("dischargedAt", patient.getDischargedAt().toString());
        payload.put("dischargedBy", patient.getDischargedBy().toString());
        payload.put("dischargeNoteId", patient.getDischargeNoteId().toString());
        OutboxEvent event = new OutboxEvent();
        event.setIdempotencyKey(idempotencyKey(patient));
        event.setEventType(EVENT_TYPE);
        event.setStatus(OutboxStatus.PENDING);
        try {
            event.setPayload(JSON.writeValueAsString(payload));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise " + EVENT_TYPE, e); // rolls the discharge back too
        }
        event.setAttempts(0);
        event.setNextRetryAt(patient.getDischargedAt());
        return event;
    }

    static String idempotencyKey(Patient patient) {
        return "patient-discharged:" + patient.getPublicId() + ":" + patient.getDischargedAt();
    }

    // Phase 8 ward rule: only a doctor assigned to the patient's ward.
    private static void requireWardDoctor(UUID doctorWardId, UUID patientWardId) {
        if (doctorWardId == null || !Objects.equals(doctorWardId, patientWardId)) {
            throw new AccessDeniedException("Only a doctor of the patient's ward may discharge this patient");
        }
    }

    // RECOVERY is ADMITTED with no active emergency (the emergency is checked with round-service).
    private static void requireAdmitted(Patient patient) {
        if (patient.getStatus() != PatientStatus.ADMITTED) {
            throw new PatientStateConflictException("Only an admitted patient can be discharged (status " + patient.getStatus() + ")");
        }
    }

    // Discharged patients keep their ward only in dischargedFromWardId; rows discharged before 10c still have wardId.
    private static UUID wardOf(Patient patient) {
        return patient.getDischargedFromWardId() != null ? patient.getDischargedFromWardId() : patient.getWardId();
    }

    private Patient find(UUID publicId) {
        return patientRepository.findByPublicId(publicId)
                .orElseThrow(() -> new PatientNotFoundException("No patient with that public id"));
    }
}
