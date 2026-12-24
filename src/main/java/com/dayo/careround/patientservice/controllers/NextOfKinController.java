package com.dayo.careround.patientservice.controllers;

import com.dayo.careround.patientservice.audit.PatientAccess;
import com.dayo.careround.patientservice.services.PatientService;
import com.dayo.careround.patientservice.dto.request.ConfirmVerificationRequest;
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
    private final PatientService patientService;
    private final PatientAccess access;

    private void open(UUID patientPublicId) {
        access.open(patientPublicId, patientService.wardOf(patientPublicId));
    }

    @PostMapping
    @PreAuthorize("hasRole('NURSE') or hasRole('DOCTOR') or hasRole('ADMIN')")
    public ResponseEntity<NextOfKinResponse> add(
            @PathVariable UUID patientPublicId,
            @Valid @RequestBody AddNextOfKinRequest request) {
        open(patientPublicId);
        return ResponseEntity.status(HttpStatus.CREATED).body(nextOfKinService.add(patientPublicId, request));
    }

    @GetMapping
    public ResponseEntity<List<NextOfKinResponse>> list(@PathVariable UUID patientPublicId) {
        open(patientPublicId);
        access.read("NEXT_OF_KIN", null, patientPublicId);
        return ResponseEntity.ok(nextOfKinService.listForPatient(patientPublicId));
    }

    // Sends a one-time code to the contact's phone.
    @PostMapping("/{nextOfKinId}/verification-code")
    @PreAuthorize("hasRole('NURSE') or hasRole('DOCTOR') or hasRole('ADMIN')")
    public ResponseEntity<VerificationRequestedResponse> requestVerification(@PathVariable UUID patientPublicId, @PathVariable UUID nextOfKinId,
                                                                             @AuthenticationPrincipal CareRoundPrincipal principal) {
        open(patientPublicId);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(verificationService.request(patientPublicId, nextOfKinId, principal.userId()));
    }

    // PRD section 10: the code the contact read back. Their opt-in.
    @PostMapping("/{nextOfKinId}/verify")
    @PreAuthorize("hasRole('NURSE') or hasRole('DOCTOR') or hasRole('ADMIN')")
    public ResponseEntity<NextOfKinResponse> confirmVerification(@PathVariable UUID patientPublicId, @PathVariable UUID nextOfKinId,
                                                                 @Valid @RequestBody ConfirmVerificationRequest request,
                                                                 @AuthenticationPrincipal CareRoundPrincipal principal) {
        open(patientPublicId);
        return ResponseEntity.ok(verificationService.confirm(patientPublicId, nextOfKinId, request.code(), principal.userId()));
    }

    // The contact no longer wants messages.
    @PostMapping("/{nextOfKinId}/revoke")
    @PreAuthorize("hasRole('NURSE') or hasRole('DOCTOR') or hasRole('ADMIN')")
    public ResponseEntity<NextOfKinResponse> revoke(@PathVariable UUID patientPublicId, @PathVariable UUID nextOfKinId,
                                                    @AuthenticationPrincipal CareRoundPrincipal principal) {
        open(patientPublicId);
        return ResponseEntity.ok(verificationService.revoke(patientPublicId, nextOfKinId, principal.userId()));
    }

    @DeleteMapping("/{nextOfKinId}")
    @PreAuthorize("hasRole('NURSE') or hasRole('DOCTOR') or hasRole('ADMIN')")
    public ResponseEntity<Void> remove(
            @PathVariable UUID patientPublicId,
            @PathVariable UUID nextOfKinId,
            @AuthenticationPrincipal CareRoundPrincipal principal) {
        open(patientPublicId);
        nextOfKinService.remove(patientPublicId, nextOfKinId, principal.userId());
        return ResponseEntity.noContent().build();
    }
}