package com.dayo.careround.patientservice.exception;

// 503: round-service could not be asked, so the discharge note cannot be proved.
public class RoundServiceUnavailableException extends RuntimeException {
    public RoundServiceUnavailableException(String message) {
        super(message);
    }

    public RoundServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
