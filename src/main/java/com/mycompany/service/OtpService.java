
package com.mycompany.service;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class OtpService {

    private record ExpiringValue(String value, Instant expiresAt) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }

    private final StringRedisTemplate redisTemplate;
    private final SecureRandom secureRandom = new SecureRandom();
    private final EmailService emailService;
    private final String redisHost;
    private final int redisPort;
    private final Map<String, ExpiringValue> fallbackStore = new ConcurrentHashMap<>();

    // Constructor
    public OtpService(StringRedisTemplate redisTemplate,
                      EmailService emailService,
                      @Value("${spring.data.redis.host:localhost}") String redisHost,
                      @Value("${spring.data.redis.port:6379}") int redisPort) {
        this.redisTemplate = redisTemplate;
        this.emailService = emailService;
        this.redisHost = redisHost;
        this.redisPort = redisPort;
    }

    // Generate and send OTP
    public void sendOtp(String email) {
        String normalizedEmail = normalizeEmail(email);
        String otp = generateOtp(normalizedEmail);
        try {
            emailService.sendOtpEmail(normalizedEmail, otp);
        } catch (RuntimeException ex) {
            deleteKey("otp:" + normalizedEmail);
            throw ex;
        }
    }

    // Generate six-digit OTP and store for 5 minutes
    public String generateOtp(String email) {
        String normalizedEmail = normalizeEmail(email);
        String otp = String.format("%06d",
                secureRandom.nextInt(1000000));

        setWithTtl("otp:" + normalizedEmail, otp, Duration.ofMinutes(5));
        return otp;
    }

    // Verify OTP
    public boolean verifyOtp(String email, String enteredOtp) {
        String normalizedEmail = normalizeEmail(email);

        if (isAttemptLimitReached(normalizedEmail)) {
            throw new IllegalStateException(
                    "Maximum 3 OTP attempts reached. Try again after 15 minutes."
            );
        }

        if (enteredOtp == null || enteredOtp.isBlank()) {
            return false;
        }

        String otpKey = "otp:" + normalizedEmail;
        String storedOtp = getValue(otpKey);

        if (storedOtp != null && storedOtp.equals(enteredOtp.trim())) {
            deleteKey(otpKey);
            deleteKey("otp:attempts:" + normalizedEmail);
            return true;
        }

        if (incrementAttempts(normalizedEmail) >= 3) {
            throw new IllegalStateException(
                    "Maximum 3 OTP attempts reached. Try again after 15 minutes."
            );
        }

        return false;
    }

    // Check maximum attempts
    public boolean isAttemptLimitReached(String email) {
        String attempts = getValue("otp:attempts:" + normalizeEmail(email));
        if (attempts == null) {
            return false;
        }
        return Integer.parseInt(attempts) >= 3;
    }

    // Increment attempts and set 15-minute expiry
    public long incrementAttempts(String email) {
        String attemptKey = "otp:attempts:" + normalizeEmail(email);
        if (isRedisReachable()) {
            try {
                Long attempts = redisTemplate.opsForValue().increment(attemptKey);
                if (attempts != null && attempts == 1) {
                    redisTemplate.expire(attemptKey, Duration.ofMinutes(15));
                }
                return attempts != null ? attempts : 1L;
            } catch (DataAccessException ignored) {
                // Fall back to in-memory store when Redis is unavailable.
            }
        }

        ExpiringValue updated = fallbackStore.compute(attemptKey, (key, existing) -> {
            if (existing == null || existing.isExpired()) {
                return new ExpiringValue("1", Instant.now().plus(Duration.ofMinutes(15)));
            }
            long next = Long.parseLong(existing.value()) + 1;
            return new ExpiringValue(String.valueOf(next), existing.expiresAt());
        });
        return Long.parseLong(updated.value());
    }

    private void setWithTtl(String key, String value, Duration ttl) {
        if (isRedisReachable()) {
            try {
                redisTemplate.opsForValue().set(key, value, ttl);
                return;
            } catch (DataAccessException ignored) {
                // Fall back to in-memory store when Redis is unavailable.
            }
        }
        fallbackStore.put(key, new ExpiringValue(value, Instant.now().plus(ttl)));
    }

    private String getValue(String key) {
        if (isRedisReachable()) {
            try {
                return redisTemplate.opsForValue().get(key);
            } catch (DataAccessException ignored) {
                // Fall back to in-memory store when Redis is unavailable.
            }
        }
        ExpiringValue entry = fallbackStore.get(key);
        if (entry == null || entry.isExpired()) {
            fallbackStore.remove(key, entry);
            return null;
        }
        return entry.value();
    }

    private void deleteKey(String key) {
        fallbackStore.remove(key);
        if (isRedisReachable()) {
            try {
                redisTemplate.delete(key);
            } catch (DataAccessException ignored) {
                // Ignore cleanup failure when Redis is unavailable.
            }
        }
    }

    private boolean isRedisReachable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(redisHost, redisPort), 200);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        return email.trim().toLowerCase();
    }
}
