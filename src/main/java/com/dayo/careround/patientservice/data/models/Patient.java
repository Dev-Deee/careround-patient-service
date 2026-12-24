package com.dayo.careround.patientservice.data.models;

import com.dayo.careround.patientservice.data.models.enums.PatientStatus;
import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.UUID;

@Data
@Entity
@Table(name = "patients")
public class Patient {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, updatable = false)
    private UUID publicId = UUID.randomUUID();

    @Column(nullable = false)
    private String firstName;

    @Column(nullable = false)
    private String lastName;

    // Null once discharged: the bed is released (dischargedFromWardId keeps the ward). Existing databases need
    // ALTER TABLE patients ALTER COLUMN ward_id / bed_number DROP NOT NULL; ddl-auto=update does not relax them.
    @Column
    private UUID wardId;

    @Column
    private String bedNumber;

    @Column
    private String photo;

    @Column
    private String phoneNumber;

    @Column
    private String email;

    @Column(nullable = false)
    private LocalDate dateOfBirth;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PatientStatus status;

    // When the current admission started. Null for patients created before Phase 10c: no lower bound for the note.
    @Column
    private Instant admittedAt;

    @Column
    private Instant dischargedAt;

    @Column
    private UUID dischargedBy; // the discharging doctor's token sub

    @Column
    private UUID dischargedFromWardId;

    @Column
    private UUID dischargeNoteId; // the COMMITTED DISCHARGE note in round-service that satisfied FR-4.1

    // The ward now, or the one a discharged patient left (rows discharged before 10c still have wardId).
    public UUID lastWard() {
        return dischargedFromWardId != null ? dischargedFromWardId : wardId;
    }

    // Computed, never persisted — age changes with time and must never go stale in storage
    @Transient
    public int getAge() {
        return Period.between(dateOfBirth, LocalDate.now()).getYears();
    }
}