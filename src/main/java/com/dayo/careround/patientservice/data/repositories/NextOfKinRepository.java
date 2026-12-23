package com.dayo.careround.patientservice.data.repositories;

import com.dayo.careround.patientservice.data.models.NextOfKin;
import org.springframework.data.jpa.repository.JpaRepository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NextOfKinRepository extends JpaRepository<NextOfKin, UUID> {
    List<NextOfKin> findByPatientIdOrderByPriorityOrderAsc(UUID patientId);

    // Code requests, attempts and consent changes for one contact run one at a time.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from NextOfKin n where n.id = :id and n.patientId = :patientId")
    Optional<NextOfKin> findForUpdate(@Param("id") UUID id, @Param("patientId") UUID patientId);

    Optional<NextOfKin> findByVerificationId(UUID verificationId);
}