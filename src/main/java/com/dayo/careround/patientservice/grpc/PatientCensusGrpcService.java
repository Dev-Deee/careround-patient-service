package com.dayo.careround.patientservice.grpc;
import com.dayo.careround.patientservice.services.VerificationCodeStore;
import java.time.Clock;
import com.dayo.careround.patientservice.data.models.NextOfKin;
import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.models.enums.PatientStatus;
import com.dayo.careround.patientservice.data.repositories.NextOfKinRepository;
import com.dayo.careround.patientservice.data.repositories.PatientRepository;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import net.devh.boot.grpc.server.service.GrpcService;

import java.util.UUID;
import java.util.List;

@GrpcService
@RequiredArgsConstructor
public class PatientCensusGrpcService extends PatientCensusServiceGrpc.PatientCensusServiceImplBase {

    private final PatientRepository patientRepository;
    private final NextOfKinRepository nextOfKinRepository;
    private final VerificationCodeStore codeStore;
    private final Clock clock;

    @Override
    public void getAdmittedCount(WardCensusRequest request, StreamObserver<WardCensusResponse> responseObserver) {
        UUID wardId = parseId(request.getWardId(), "ward_id", responseObserver);
        if (wardId == null) return;

        int count = patientRepository.countByWardIdAndStatus(wardId, PatientStatus.ADMITTED);

        WardCensusResponse response = WardCensusResponse.newBuilder()
                .setAdmittedCount(count)
                .build();

        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    @Override
    public void patientExists(PatientExistsRequest request, StreamObserver<PatientExistsResponse> responseObserver) {
        UUID publicId = parseId(request.getPatientId(), "patient_id", responseObserver);
        if (publicId == null) return;
        // ward_id lets callers (e.g. emergency declare) scope events to the patient's ward without a second call.
        // Empty when the patient does not exist, and when discharged (the bed is released; status says DISCHARGED).
        PatientExistsResponse response = patientRepository.findByPublicId(publicId)
                .map(p -> PatientExistsResponse.newBuilder().setExists(true)
                        .setWardId(p.getWardId() != null ? p.getWardId().toString() : "")
                        .setLastWardId(p.lastWard() != null ? p.lastWard().toString() : "")
                        .setStatus(p.getStatus().name()).build())
                .orElseGet(() -> PatientExistsResponse.newBuilder().setExists(false).build());

        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    @Override
    public void getPrimaryNextOfKin(NextOfKinRequest request, StreamObserver<com.dayo.careround.patientservice.grpc.NextOfKinResponse> responseObserver) {
        UUID patientPublicId = parseId(request.getPatientId(), "patient_id", responseObserver);
        if (patientPublicId == null) return;

        Patient patient = patientRepository.findByPublicId(patientPublicId).orElse(null);

        com.dayo.careround.patientservice.grpc.NextOfKinResponse.Builder builder =
                com.dayo.careround.patientservice.grpc.NextOfKinResponse.newBuilder();

        // Unknown patient is an error, distinct from a known patient with no next-of-kin (found=false).
        if (patient == null) {
            responseObserver.onError(Status.NOT_FOUND
                    .withDescription("No patient with id " + patientPublicId)
                    .asRuntimeException());
            return;
        } else {
            List<NextOfKin> kin = nextOfKinRepository.findByPatientIdOrderByPriorityOrderAsc(patient.getId());
            // Only a verified contact who has not revoked: nobody else's details leave this service.
            NextOfKin primary = kin.stream().filter(NextOfKin::mayBeNotified).findFirst().orElse(null);
            if (primary == null) {
                builder.setFound(false).setReason(kin.isEmpty() ? "NONE_RECORDED" : "NONE_VERIFIED");
            } else {
                builder.setFound(true)
                        .setVerified(true)
                        .setFirstName(primary.getFirstName())
                        .setLastName(primary.getLastName())
                        .setPhone(primary.getPhone())
                        .setEmail(primary.getEmail() != null ? primary.getEmail() : "")
                        .setLanguagePreference(primary.getLanguagePreference() != null ? primary.getLanguagePreference() : "");
            }
        }

        responseObserver.onNext(builder.build());
        responseObserver.onCompleted();
    }

    @Override
    public void getNextOfKinVerification(NextOfKinVerificationRequest request, StreamObserver<NextOfKinVerificationResponse> responseObserver) {
        UUID verificationId = parseId(request.getVerificationId(), "verification_id", responseObserver);
        if (verificationId == null) return;
        NextOfKinVerificationResponse.Builder builder = NextOfKinVerificationResponse.newBuilder();
        nextOfKinRepository.findByVerificationId(verificationId)
                .filter(kin -> clock.instant().isBefore(kin.getVerificationExpiresAt()))
                .ifPresent(kin -> codeStore.get(verificationId)
                        .ifPresent(code -> builder.setFound(true).setPhone(kin.getPhone()).setCode(code)
                                .setLanguagePreference(kin.getLanguagePreference() != null ? kin.getLanguagePreference() : "")));
        responseObserver.onNext(builder.build());
        responseObserver.onCompleted();
    }

    // Malformed ids are the caller's fault: INVALID_ARGUMENT instead of an opaque UNKNOWN from UUID.fromString.
    private static UUID parseId(String value, String field, StreamObserver<?> responseObserver) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription(field + " is not a valid UUID: '" + value + "'")
                    .asRuntimeException());
            return null;
        }
    }
}
