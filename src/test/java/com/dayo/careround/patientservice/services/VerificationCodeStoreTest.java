package com.dayo.careround.patientservice.services;

import com.dayo.careround.patientservice.exception.CodeStoreUnavailableException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class VerificationCodeStoreTest {

    private static final String PHONE = "+2348031234567";
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final VerificationCodeStore store = new VerificationCodeStore(redis);

    @Test
    @SuppressWarnings("unchecked")
    void aReservationCountsAndSetsTheExpiryInOneStepUnderAHashedKey() {
        when(redis.execute(eq(VerificationCodeStore.RESERVE), any(List.class), any(), any())).thenReturn(1L, 0L);
        assertThat(store.reserve(PHONE, 10)).isTrue();
        assertThat(store.reserve(PHONE, 10)).isFalse();
        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        verify(redis, times(2)).execute(eq(VerificationCodeStore.RESERVE), keys.capture(), eq("10"), eq("86400"));
        assertThat(keys.getValue()).hasSize(1).allSatisfy(k -> assertThat(k).startsWith("nok-verification-sent:").doesNotContain("8031234567"));
        // The TTL is repaired whenever it is missing, not only at the first count.
        assertThat(VerificationCodeStore.RESERVE.getScriptAsString()).contains("'TTL'").contains("'EXPIRE'").contains("'DECR'");
        store.release(PHONE);
        verify(redis).execute(VerificationCodeStore.RELEASE, keys.getValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    void nothingIsReservedWhileRedisIsDown() {
        when(redis.execute(eq(VerificationCodeStore.RESERVE), any(List.class), any(), any())).thenThrow(new RedisConnectionFailureException("down"));
        assertThatThrownBy(() -> store.reserve(PHONE, 10)).isInstanceOf(CodeStoreUnavailableException.class);
    }
}
