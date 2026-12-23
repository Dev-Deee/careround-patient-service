package com.dayo.careround.patientservice.data.repositories;

import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.models.enums.PatientStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PatientRepository extends JpaRepository<Patient, UUID> {
    Optional<Patient> findByPublicId(UUID publicId);

    // Serialises discharges of one patient: the second caller waits, then sees DISCHARGED and changes nothing.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Patient p where p.publicId = :publicId")
    Optional<Patient> findForUpdateByPublicId(@Param("publicId") UUID publicId);
    List<Patient> findByWardId(UUID wardId);
    Page<Patient> findByWardId(UUID wardId, Pageable pageable);
    Page<Patient> findByWardIdAndStatus(UUID wardId, PatientStatus status, Pageable pageable);

    @Query("select p from Patient p where p.wardId = :wardId or p.dischargedFromWardId = :wardId")
    Page<Patient> findInWardOrDischargedFrom(@Param("wardId") UUID wardId, Pageable pageable);

    @Query("select p from Patient p where (p.wardId = :wardId or p.dischargedFromWardId = :wardId) and p.status = :status")
    Page<Patient> findInWardOrDischargedFromWithStatus(@Param("wardId") UUID wardId, @Param("status") PatientStatus status,
                                                       Pageable pageable);
    Page<Patient> findByWardIdAndStatusNot(UUID wardId, PatientStatus status, Pageable pageable);
    List<Patient> findByPublicIdIn(Collection<UUID> publicIds);
    int countByWardIdAndStatus(UUID wardId, PatientStatus status);
}