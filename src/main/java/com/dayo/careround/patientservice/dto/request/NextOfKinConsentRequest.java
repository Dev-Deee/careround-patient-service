package com.dayo.careround.patientservice.dto.request;

import jakarta.validation.constraints.NotNull;

public record NextOfKinConsentRequest(@NotNull Boolean given) {}
