package com.dayo.careround.patientservice.services;

import com.dayo.careround.patientservice.exception.CodeStoreUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/** Holds a code in Redis until notification-service has sent it. Codes never go through Kafka or a log. */
@Slf4j
@Component
@RequiredArgsConstructor
public class VerificationCodeStore {

    private final StringRedisTemplate redis;

    public void put(UUID verificationId, String code, Duration ttl) {
        try {
            redis.opsForValue().set(key(verificationId), code, ttl);
        } catch (DataAccessException e) {
            log.warn("Verification {} refused: Redis is unavailable ({})", verificationId, e.getClass().getSimpleName());
            throw new CodeStoreUnavailableException("Verification is temporarily unavailable, please try again");
        }
    }

    // Lets a Redis failure through, so notification-service retries instead of giving up on the code.
    public Optional<String> get(UUID verificationId) {
        return Optional.ofNullable(redis.opsForValue().get(key(verificationId)));
    }

    // Best effort: the entry expires by itself.
    public void remove(UUID verificationId) {
        try {
            redis.delete(key(verificationId));
        } catch (DataAccessException e) {
            log.debug("Code of verification {} left to expire", verificationId);
        }
    }

    private static String key(UUID verificationId) {
        return "nok-verification:" + verificationId;
    }
}
