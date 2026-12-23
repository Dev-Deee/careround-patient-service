package com.dayo.careround.patientservice.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ConfirmVerificationRequest(@NotNull @Pattern(regexp = "[0-9]{6}", message = "must be 6 digits") String code) {
    // The generated toString would print the code.
    @Override
    public String toString() {
        return "ConfirmVerificationRequest[code=***]";
    }
}
