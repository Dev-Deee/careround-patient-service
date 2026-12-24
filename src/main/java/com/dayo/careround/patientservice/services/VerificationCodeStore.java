package com.dayo.careround.patientservice.services;

import com.dayo.careround.patientservice.exception.CodeStoreUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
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

    // One atomic step: requests at the same moment cannot pass the limit together, and a counter never stays without an
    // expiry, which would block the number for good.
    static final RedisScript<Long> RESERVE = RedisScript.of("""
            local n = redis.call('INCR', KEYS[1])
            if redis.call('TTL', KEYS[1]) < 0 then redis.call('EXPIRE', KEYS[1], ARGV[2]) end
            if n > tonumber(ARGV[1]) then redis.call('DECR', KEYS[1]) return 0 end
            return 1""", Long.class);

    // Never below zero, and never creates a counter: the window may have ended since the reservation.
    static final RedisScript<Long> RELEASE = RedisScript.of("""
            if tonumber(redis.call('GET', KEYS[1]) or '0') > 0 then return redis.call('DECR', KEYS[1]) end
            return 0""", Long.class);

    // Takes one of the phone number's codes for the day, over all contacts: deleting and adding a contact again does not
    // reset it. False when none is left.
    public boolean reserve(String phone, int perDay) {
        try {
            Long reserved = redis.execute(RESERVE, List.of(phoneKey(phone)), String.valueOf(perDay), String.valueOf(Duration.ofDays(1).toSeconds()));
            return reserved != null && reserved == 1;
        } catch (DataAccessException e) {
            throw new CodeStoreUnavailableException("Verification is temporarily unavailable, please try again");
        }
    }

    // For a request that was refused after all. Best effort: at worst the number has one code less today.
    public void release(String phone) {
        try {
            redis.execute(RELEASE, List.of(phoneKey(phone)));
        } catch (DataAccessException e) {
            log.debug("A reserved verification was not given back: Redis is unavailable");
        }
    }

    // Hashed so that the number is not readable at a glance; it could still be found by trying every number.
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
