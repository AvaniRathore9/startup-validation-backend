
package com.mycompany.controller;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.service.OtpService;

@RestController
@RequestMapping("/api/otp")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" })
public class OtpController {

    private static final Logger log = LoggerFactory.getLogger(OtpController.class);

    private final OtpService otpService;

    public OtpController(OtpService otpService) {
        this.otpService = otpService;
    }

    // Send OTP
    @PostMapping("/send")
    public ResponseEntity<?> sendOtp(
            @RequestParam(required = false) String email,
            @RequestBody(required = false) Map<String, String> request) {

        String targetEmail = resolveValue(email, request, "email");

        if (targetEmail == null || targetEmail.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Email is required"));
        }

        try {
            otpService.sendOtp(targetEmail);
            return ResponseEntity.ok(
                    Map.of("message", "OTP sent successfully"));
        } catch (Exception e) {
            log.error("Failed to send OTP to {}", targetEmail, e);
            return ResponseEntity.internalServerError()
                    .body(Map.of("message", "Unable to send OTP"));
        }
    }

    // Verify OTP
    @PostMapping("/verify")
    public ResponseEntity<?> verifyOtp(
            @RequestParam(required = false) String email,
            @RequestParam(required = false) String otp,
            @RequestBody(required = false) Map<String, String> request) {

        String targetEmail = resolveValue(email, request, "email");
        String targetOtp = resolveValue(otp, request, "otp");

        if (targetEmail == null || targetEmail.isBlank()
                || targetOtp == null || targetOtp.isBlank()) {

            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Email and OTP are required"));
        }

        try {
            boolean verified = otpService.verifyOtp(targetEmail, targetOtp);

            if (verified) {
                return ResponseEntity.ok(
                        Map.of("message", "OTP verified successfully"));
            }

            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Invalid or expired OTP"));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            log.error("Failed to verify OTP for {}", targetEmail, e);
            return ResponseEntity.internalServerError()
                    .body(Map.of("message", "Unable to verify OTP"));
        }
    }

    private String resolveValue(String paramValue, Map<String, String> body, String key) {
        if (paramValue != null && !paramValue.isBlank()) {
            return paramValue;
        }
        return body != null ? body.get(key) : null;
    }
}
