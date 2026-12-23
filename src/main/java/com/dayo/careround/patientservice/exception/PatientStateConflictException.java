package com.dayo.careround.patientservice.exception;

// 409: the patient's state does not allow this (no discharge note, an active emergency, wrong status).
public class PatientStateConflictException extends RuntimeException {
    public PatientStateConflictException(String message) {
        super(message);
    }

    public PatientStateConflictException(String message, Throwable cause) {
        super(message, cause);
    }
}
