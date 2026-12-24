package com.dayo.careround.patientservice.exception;

public class VerificationLimitException extends RuntimeException {
    public VerificationLimitException(String message) {
        super(message);
    }
}
