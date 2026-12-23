package com.dayo.careround.patientservice.controllers;

import com.dayo.careround.patientservice.dto.request.ConfirmVerificationRequest;
import com.dayo.careround.patientservice.dto.request.NextOfKinConsentRequest;
import com.dayo.careround.patientservice.dto.response.VerificationRequestedResponse;
import com.dayo.careround.patientservice.security.CareRoundPrincipal;
import com.dayo.careround.patientservice.services.NextOfKinVerificationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.dayo.careround.patientservice.dto.request.AddNextOfKinRequest;
import com.dayo.careround.patientservice.dto.response.NextOfKinResponse;
import com.dayo.careround.patientservice.services.NextOfKinService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/patients/{patientPublicId}/next-of-kin")
@RequiredArgsConstructor
public class NextOfKinController {

    private final NextOfKinService nextOfKinService;
    private final NextOfKinVerificationService verificationService;

    @PostMapping
    @PreAuthorize("hasRole('NURSE') or hasRole('DOCTOR') or hasRole('ADMIN')")
    public ResponseEntity<NextOfKinResponse> add(
            @PathVariable UUID patientPublicId,
            @Valid @RequestBody AddNextOfKinRequest request,
            @AuthenticationPrincipal CareRoundPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(nextOfKinService.add(patientPublicId, request, principal.userId()));
    }

    @GetMapping
    public ResponseEntity<List<NextOfKinResponse>> list(@PathVariable UUID patientPublicId) {
        return ResponseEntity.ok(nextOfKinService.listForPatient(patientPublicId));
    }

    // Records what the contact said; withdrawing stops messages at once.
    @PutMapping("/{nextOfKinId}/consent")
    @PreAuthorize("hasRole('NURSE') or hasRole('DOCTOR') or hasRole('ADMIN')")
    public ResponseEntity<NextOfKinResponse> consent(@PathVariable UUID patientPublicId, @PathVariable UUID nextOfKinId,
                                                     @Valid @RequestBody NextOfKinConsentRequest request,
                                                     @AuthenticationPrincipal CareRoundPrincipal principal) {
        return ResponseEntity.ok(verificationService.recordConsent(patientPublicId, nextOfKinId, request.given(), principal.userId()));
    }

    // Sends a one-time code to the contact's phone.
    @PostMapping("/{nextOfKinId}/verification")
    @PreAuthorize("hasRole('NURSE') or hasRole('DOCTOR') or hasRole('ADMIN')")
    public ResponseEntity<VerificationRequestedResponse> requestVerification(@PathVariable UUID patientPublicId, @PathVariable UUID nextOfKinId,
                                                                             @AuthenticationPrincipal CareRoundPrincipal principal) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(verificationService.request(patientPublicId, nextOfKinId, principal.userId()));
    }

    @PostMapping("/{nextOfKinId}/verification/confirm")
    @PreAuthorize("hasRole('NURSE') or hasRole('DOCTOR') or hasRole('ADMIN')")
    public ResponseEntity<NextOfKinResponse> confirmVerification(@PathVariable UUID patientPublicId, @PathVariable UUID nextOfKinId,
                                                                 @Valid @RequestBody ConfirmVerificationRequest request,
                                                                 @AuthenticationPrincipal CareRoundPrincipal principal) {
        return ResponseEntity.ok(verificationService.confirm(patientPublicId, nextOfKinId, request.code(), principal.userId()));
    }

    @DeleteMapping("/{nextOfKinId}")
    @PreAuthorize("hasRole('NURSE') or hasRole('DOCTOR') or hasRole('ADMIN')")
    public ResponseEntity<Void> remove(
            @PathVariable UUID patientPublicId,
            @PathVariable UUID nextOfKinId) {
        nextOfKinService.remove(patientPublicId, nextOfKinId);
        return ResponseEntity.noContent().build();
    }
}