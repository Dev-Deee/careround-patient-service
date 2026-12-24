package com.dayo.careround.patientservice.grpc;

import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.Status;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class OnlyNotificationServiceTest {

    private static final String KEY = "k".repeat(32);
    private final OnlyNotificationService guard = new OnlyNotificationService(KEY);

    @SuppressWarnings("unchecked")
    private boolean allowed(MethodDescriptor<?, ?> method, String key) {
        ServerCall<Object, Object> call = mock(ServerCall.class);
        ServerCallHandler<Object, Object> next = mock(ServerCallHandler.class);
        when(call.getMethodDescriptor()).thenReturn((MethodDescriptor<Object, Object>) method);
        Metadata headers = new Metadata();
        if (key != null) headers.put(OnlyNotificationService.KEY, key);
        guard.interceptCall(call, headers, next);
        boolean passed = !mockingDetails(next).getInvocations().isEmpty();
        verify(call, times(passed ? 0 : 1)).close(argThat(s -> s.getCode() == Status.Code.UNAUTHENTICATED), any());
        return passed;
    }

    @Test
    void onlyACallerWithTheKeyGetsThem() {
        for (MethodDescriptor<?, ?> method : PatientCensusServiceGrpc.getServiceDescriptor().getMethods()) {
            boolean guarded = OnlyNotificationService.GUARDED.contains(method.getFullMethodName());
            assertThat(allowed(method, null)).isEqualTo(!guarded);
            assertThat(allowed(method, KEY + "x")).isEqualTo(!guarded);
            assertThat(allowed(method, KEY)).isTrue();
        }
        assertThat(OnlyNotificationService.GUARDED).hasSize(2);
    }

    @Test
    void aShortKeyStopsTheService() {
        assertThatThrownBy(() -> new OnlyNotificationService("change-me")).isInstanceOf(IllegalStateException.class).hasMessageNotContaining("change-me");
    }
}
