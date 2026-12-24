package com.dayo.careround.patientservice.data.repositories;

import com.dayo.careround.patientservice.data.models.ConsentRecord;
import com.dayo.careround.patientservice.data.models.enums.ConsentPurpose;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ConsentRecordRepository extends JpaRepository<ConsentRecord, UUID> {
    List<ConsentRecord> findBySubjectAndPurposeAndRevokedAtIsNull(UUID subject, ConsentPurpose purpose);
}
