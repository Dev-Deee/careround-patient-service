package com.dayo.careround.patientservice.dto.response;

import java.time.Instant;
import java.util.UUID;

// The code itself is never returned to staff: only the contact receives it.
public record VerificationRequestedResponse(UUID nextOfKinId, Instant expiresAt) {}
