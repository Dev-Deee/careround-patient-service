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

    // Codes sent to one phone number in the last day, over all contacts: deleting and adding a contact again does not reset it.
    public int sentTo(String phone) {
        try {
            String count = redis.opsForValue().get(phoneKey(phone));
            return count == null ? 0 : Integer.parseInt(count);
        } catch (DataAccessException e) {
            throw new CodeStoreUnavailableException("Verification is temporarily unavailable, please try again");
        }
    }

    public void countSentTo(String phone) {
        try {
            Long count = redis.opsForValue().increment(phoneKey(phone));
            if (count != null && count == 1) redis.expire(phoneKey(phone), Duration.ofDays(1));
        } catch (DataAccessException e) {
            log.warn("A verification was sent but not counted: Redis is unavailable");
        }
    }

    // A hash, so that no phone number is kept in Redis.
    private static String phoneKey(String phone) {
        try {
            return "nok-verification-sent:" + java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(phone.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String key(UUID verificationId) {
        return "nok-verification:" + verificationId;
    }
}
