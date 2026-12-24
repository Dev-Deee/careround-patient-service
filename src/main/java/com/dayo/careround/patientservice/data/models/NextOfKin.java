package com.dayo.careround.patientservice.data.models;

import com.dayo.careround.patientservice.data.models.enums.ConsentStatus;
import com.dayo.careround.patientservice.data.models.enums.NextOfKinRelationship;
import jakarta.persistence.*;
import lombok.Data;
import lombok.ToString;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;
import java.util.UUID;

@Data
@DynamicUpdate // a priority shift must not write back a consent it read earlier
@Entity
@Table(name = "next_of_kin", uniqueConstraints = {
        @UniqueConstraint(columnNames = {"patient_id", "priority_order"})
})
public class NextOfKin {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(nullable = false)
    private String firstName;

    @Column(nullable = false)
    private String lastName;

    @Column(nullable = false)
    private String phone;

    @Column
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NextOfKinRelationship relationship;

    @Column
    private String languagePreference;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "priority_order", nullable = false)
    private int priorityOrder;

    // Consent to family messages. Null on rows from before 11a, which means PENDING.
    @Enumerated(EnumType.STRING)
    @Column
    private ConsentStatus consentStatus;

    @Column
    private Instant verifiedAt;

    @Column
    private Instant revokedAt;

    // The open verification, if any. Only a hash of the code is stored.
    @Column
    private UUID verificationId;

    @ToString.Exclude
    @Column
    private String verificationCodeHash;

    @Column
    private Instant verificationSentAt;

    @Column
    private Instant verificationExpiresAt;

    @Column
    private Integer verificationAttempts;

    @Column
    private Instant verificationDayStart;

    @Column
    private Integer verificationsInDay;

    public ConsentStatus consentStatusOrPending() {
        return consentStatus != null ? consentStatus : ConsentStatus.PENDING;
    }

    public boolean mayBeNotified() {
        return consentStatus == ConsentStatus.VERIFIED && verifiedAt != null && revokedAt == null;
    }

    public void clearVerification() {
        verificationId = null;
        verificationCodeHash = null;
        verificationExpiresAt = null;
        verificationAttempts = null;
    }
}