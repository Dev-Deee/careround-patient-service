package com.dayo.careround.patientservice.dto.response;

import com.dayo.careround.patientservice.data.models.enums.PatientStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record PatientResponse(
        UUID publicId,
        String firstName,
        String lastName,
        String phoneNumber,
        String email,
        UUID wardId,
        String bedNumber,
        String photo,
        LocalDate dateOfBirth,
        int age,
        PatientStatus status,
        // Phase 10c, additive. Null until discharged; admittedAt is null for patients created before 10c.
        Instant admittedAt,
        Instant dischargedAt,
        UUID dischargedBy,
        UUID dischargedFromWardId,
        UUID dischargeNoteId
) {}
