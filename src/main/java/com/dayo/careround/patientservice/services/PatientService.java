package com.dayo.careround.patientservice.services;

import com.dayo.careround.patientservice.audit.PatientAccess;
import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.repositories.PatientRepository;
import com.dayo.careround.patientservice.dto.request.CreatePatientRequest;
import com.dayo.careround.patientservice.dto.request.UpdatePatientStatusRequest;
import com.dayo.careround.patientservice.dto.response.PatientResponse;
import com.dayo.careround.patientservice.exception.PatientNotFoundException;
import com.dayo.careround.patientservice.exception.PatientStateConflictException;
import com.dayo.careround.patientservice.exception.WardNotFoundException;
import com.dayo.careround.patientservice.grpc.WardVerificationClient;
import com.dayo.careround.patientservice.utils.PatientMapper;
import com.dayo.careround.patientservice.data.models.enums.PatientStatus;
import com.dayo.careround.patientservice.dto.response.PageResponse;
import com.dayo.careround.patientservice.exception.BadRequestException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PatientService {
    private  final PatientRepository patientRepository;
    private final WardVerificationClient wardVerificationClient;
    private final PatientAccess access;

    @Transactional
    public PatientResponse create(CreatePatientRequest request) {
        // A new admission cannot start discharged: that would hold a bed with no note and no PATIENT_DISCHARGED.
        if (request.status() == PatientStatus.DISCHARGED) {
            throw new BadRequestException("A patient cannot be created DISCHARGED: create them ADMITTED, then use /discharge");
        }
        if (!wardVerificationClient.wardExists(request.wardId())) {
            throw new WardNotFoundException("No ward with that id");
        }
        Patient patient = PatientMapper.toPatient(request);
        patient.setAdmittedAt(Instant.now()); // a discharge note must be committed after this (FR-4.1)
        patientRepository.save(patient);
        access.openWithoutReason(patient.getPublicId(), patient.getWardId()); // no existing record is opened
        access.wrote("CREATE", "PATIENT", patient.getPublicId(), patient.getPublicId());
        return PatientMapper.toPatientResponse(patient);
    }

    // The ward an access is judged by: the patient's own, or the one they were discharged from. 404 for an unknown patient.
    public UUID wardOf(UUID publicId) {
        return findByPublicIdOrThrow(publicId).lastWard();
    }

    // Unknown ids are absent, as in getByIds.
    public Map<UUID, UUID> wardsOf(List<UUID> ids) {
        Map<UUID, UUID> wards = new LinkedHashMap<>();
        if (ids.size() <= MAX_IDS) patientRepository.findByPublicIdIn(ids).forEach(p -> wards.put(p.getPublicId(), p.lastWard()));
        return wards;
    }

    public PatientResponse getByPublicId(UUID publicId) {
        Patient patient = findByPublicIdOrThrow(publicId);
        return PatientMapper.toPatientResponse(patient);
    }

    public static final int MAX_IDS = 100;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;
    private static final Sort WARD_ORDER = Sort.by("bedNumber", "lastName", "firstName", "publicId");

    // Ward list. DISCHARGED patients are excluded unless status=DISCHARGED or includeDischarged=true.
    // Sorted by bed number, then name; page size 20 by default, max 100.
    public Page<Patient> wardPage(UUID wardId, PatientStatus status, boolean includeDischarged, Integer page, Integer size) {
        Pageable pageable = PageRequest.of(page == null ? 0 : Math.max(page, 0),
                size == null ? DEFAULT_SIZE : Math.min(Math.max(size, 1), MAX_SIZE), WARD_ORDER);
        // A discharged patient's wardId is null; it is found by dischargedFromWardId (or wardId if discharged before 10c).
        if (status != null) return patientRepository.findInWardOrDischargedFromWithStatus(wardId, status, pageable);
        if (includeDischarged) return patientRepository.findInWardOrDischargedFrom(wardId, pageable);
        return patientRepository.findByWardIdAndStatusNot(wardId, PatientStatus.DISCHARGED, pageable);
    }

    public PageResponse<PatientResponse> getByWard(UUID wardId, PatientStatus status, boolean includeDischarged, Integer page, Integer size) {
        return PageResponse.of(wardPage(wardId, status, includeDischarged, page, size), PatientMapper::toPatientResponse);
    }

    // Deprecated bare-array form of the ward list (no page/size): same filters and order, capped at MAX_SIZE.
    public List<PatientResponse> getByWardLegacy(UUID wardId, PatientStatus status, boolean includeDischarged) {
        return wardPage(wardId, status, includeDischarged, 0, MAX_SIZE).getContent().stream()
                .map(PatientMapper::toPatientResponse)
                .toList();
    }

    // Batch lookup by publicId (max 100, any status); unknown ids are simply absent.
    public List<PatientResponse> getByIds(List<UUID> ids) {
        if (ids.size() > MAX_IDS) {
            throw new BadRequestException("At most " + MAX_IDS + " ids per request");
        }
        return patientRepository.findByPublicIdIn(ids).stream()
                .sorted(java.util.Comparator.comparing(Patient::getBedNumber, java.util.Comparator.nullsLast(String::compareTo))
                        .thenComparing(Patient::getLastName))
                .map(PatientMapper::toPatientResponse)
                .toList();
    }

    @Transactional
    public PatientResponse updateStatus(UUID publicId, UpdatePatientStatusRequest request) {
        // Discharge has its own gated endpoint (FR-4.1); this one must not bypass it. A discharged patient has
        // released its bed and there is no readmission yet, so its status is final.
        if (request.status() == PatientStatus.DISCHARGED) {
            throw new PatientStateConflictException("Use POST /api/v1/patients/{publicId}/discharge to discharge a patient");
        }
        // Row lock, as discharge takes: a PATCH that read the row before a concurrent discharge committed would
        // otherwise write the old ward, bed and status back over it.
        Patient patient = patientRepository.findForUpdateByPublicId(publicId)
                .orElseThrow(() -> new PatientNotFoundException("No patient with that public id"));
        if (patient.getStatus() == PatientStatus.DISCHARGED) {
            throw new PatientStateConflictException("A discharged patient's status cannot be changed");
        }
        patient.setStatus(request.status());
        patientRepository.save(patient);
        access.wrote("UPDATE_STATUS", "PATIENT", publicId, publicId);
        return PatientMapper.toPatientResponse(patient);
    }

    private Patient findByPublicIdOrThrow(UUID publicId) {
        return patientRepository.findByPublicId(publicId)
                .orElseThrow(() -> new PatientNotFoundException("No patient with that public id"));
    }

}
