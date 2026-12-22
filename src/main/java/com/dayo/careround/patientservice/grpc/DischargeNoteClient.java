package com.dayo.careround.patientservice.grpc;

import com.dayo.careround.patientservice.exception.RoundServiceUnavailableException;
import com.dayo.careround.roundservice.grpc.DischargeNoteRequest;
import com.dayo.careround.roundservice.grpc.DischargeNoteResponse;
import com.dayo.careround.roundservice.grpc.DischargeNoteServiceGrpc;
import io.grpc.StatusRuntimeException;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class DischargeNoteClient {

    public record DischargeNoteCheck(boolean activeEmergency, Optional<UUID> noteId, Instant committedAt) {}

    @GrpcClient("round-service")
    private DischargeNoteServiceGrpc.DischargeNoteServiceBlockingStub stub;

    @Value("${app.grpc.deadline-ms:5000}")
    private long deadlineMs;

    // Fails closed (FR-4.1): any gRPC failure, or an answer that cannot be read, is "cannot prove the note".
    public DischargeNoteCheck check(UUID patientPublicId, Instant since) {
        DischargeNoteRequest request = DischargeNoteRequest.newBuilder()
                .setPatientId(patientPublicId.toString())
                .setSince(since != null ? since.toString() : "")
                .build();
        DischargeNoteResponse reply;
        try {
            reply = stub.withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS).hasCommittedDischargeNote(request);
        } catch (StatusRuntimeException e) {
            throw new RoundServiceUnavailableException(
                    "Could not verify the discharge note (round-service: " + e.getStatus().getCode() + ")", e);
        }
        if (!reply.getFound()) {
            return new DischargeNoteCheck(reply.getActiveEmergency(), Optional.empty(), null);
        }
        try {
            return new DischargeNoteCheck(reply.getActiveEmergency(), Optional.of(UUID.fromString(reply.getNoteId())),
                    Instant.parse(reply.getCommittedAt()));
        } catch (RuntimeException e) {
            throw new RoundServiceUnavailableException("round-service returned an unreadable discharge note answer", e);
        }
    }
}
