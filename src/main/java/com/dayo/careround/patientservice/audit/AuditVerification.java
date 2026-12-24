package com.dayo.careround.patientservice.audit;

/** checkpointsChecked is null when Kafka could not be read: then only the chain itself was checked. */
public record AuditVerification(boolean intact, long entriesChecked, Integer checkpointsChecked, Long firstMismatchSeq, String problem) {
}
