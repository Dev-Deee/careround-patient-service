package com.dayo.careround.patientservice.data.models;

import com.dayo.careround.patientservice.data.models.enums.ConsentMethod;
import com.dayo.careround.patientservice.data.models.enums.ConsentPurpose;
import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;
import java.util.UUID;

/** One consent, from grant to revoke. Kept when the contact is removed; ids only, no name or contact detail. */
@Data
@Entity
@Table(name = "consent_records", indexes = @Index(name = "ix_consent_records_subject", columnList = "subject"))
public class ConsentRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    // Who consented: the next of kin's id.
    @Column(nullable = false, updatable = false)
    private UUID subject;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private ConsentPurpose purpose;

    @Column(nullable = false, updatable = false)
    private Instant grantedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private ConsentMethod method;

    // The staff member who entered the code, and the one who revoked.
    @Column(updatable = false)
    private UUID recordedBy;

    @Column
    private Instant revokedAt;

    @Column
    private UUID revokedBy;
}
