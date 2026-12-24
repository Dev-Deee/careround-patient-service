package com.dayo.careround.patientservice.grpc;

import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.interceptor.GrpcGlobalServerInterceptor;
import org.springframework.beans.factory.annotation.Value;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** This port hands out one-time codes and family contacts. Only notification-service gets them: it proves itself with a key both services hold. */
@Slf4j
@GrpcGlobalServerInterceptor
public class OnlyNotificationService implements ServerInterceptor {

    static final Metadata.Key<String> KEY = Metadata.Key.of("x-caller-key", Metadata.ASCII_STRING_MARSHALLER);
    static final Set<String> GUARDED = Stream.of(PatientCensusServiceGrpc.getGetNextOfKinVerificationMethod(), PatientCensusServiceGrpc.getGetPrimaryNextOfKinMethod())
            .map(MethodDescriptor::getFullMethodName).collect(Collectors.toUnmodifiableSet());

    private final byte[] expected;

    public OnlyNotificationService(@Value("${app.grpc.notification-key}") String key) {
        if (key.length() < 32) throw new IllegalStateException("NOTIFICATION_GRPC_KEY must be a random value of at least 32 characters");
        this.expected = key.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public <Q, A> ServerCall.Listener<Q> interceptCall(ServerCall<Q, A> call, Metadata headers, ServerCallHandler<Q, A> next) {
        String method = call.getMethodDescriptor().getFullMethodName();
        if (GUARDED.contains(method)) {
            String given = headers.get(KEY);
            if (given == null || !MessageDigest.isEqual(expected, given.getBytes(StandardCharsets.UTF_8))) {
                log.warn("Refused a call of {}: {}", method, given == null ? "the caller did not say who it is" : "wrong key");
                call.close(Status.UNAUTHENTICATED.withDescription("Only for notification-service"), new Metadata());
                return new ServerCall.Listener<>() {};
            }
        }
        return next.startCall(call, headers);
    }
}
