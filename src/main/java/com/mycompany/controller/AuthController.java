
package com.mycompany.controller;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.Repository.UserRepository;
import com.mycompany.entity.User;
import com.mycompany.service.OtpService;

@RestController
@RequestMapping("/api/auth")
@CrossOrigin(
    origins = {
        "http://localhost:5173",
        "http://127.0.0.1:5173"
    },
    allowCredentials = "true"
)
public class AuthController {

    private static final Logger log =
            LoggerFactory.getLogger(AuthController.class);

    private final AuthenticationManager authenticationManager;
    private final UserRepository userRepository;
    private final OtpService otpService;
    private final PasswordEncoder passwordEncoder;

    private final SecurityContextRepository securityContextRepository =
            new HttpSessionSecurityContextRepository();

    public AuthController(
            AuthenticationManager authenticationManager,
            UserRepository userRepository,
            OtpService otpService,
            PasswordEncoder passwordEncoder) {

        this.authenticationManager = authenticationManager;
        this.userRepository = userRepository;
        this.otpService = otpService;
        this.passwordEncoder = passwordEncoder;
    }

    // Check whether the user is logged in
    @GetMapping("/me")
    public ResponseEntity<?> getCurrentUser() {

        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {

            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        User user = userRepository.findByEmail(authentication.getName()).orElse(null);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        return ResponseEntity.ok(Map.of(
                "email", user.getEmail(),
                "message", "Login session is working",
                "user", Map.of(
                        "id", user.getId(),
                        "fullName", user.getFullName() != null ? user.getFullName() : "",
                        "email", user.getEmail(),
                        "role", user.getRole() != null ? user.getRole() : "USER",
                        "profilePhoto", user.getProfilePhoto() != null ? user.getProfilePhoto() : "",
                        "theme", user.getTheme() != null ? user.getTheme() : "Light",
                        "preferredLanguage", user.getPreferredLanguage() != null ? user.getPreferredLanguage() : "en",
                        "subscriptionPlan", user.getSubscriptionPlan() != null ? user.getSubscriptionPlan() : "FREE",
                        "subscriptionStatus", user.getSubscriptionStatus() != null ? user.getSubscriptionStatus() : "ACTIVE"
                )
        ));
    }

    // Logout user
    @PostMapping("/logout")
    public ResponseEntity<?> logout(HttpServletRequest httpRequest) {
        var session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.ok(Map.of("message", "Logged out successfully"));
    }

    // Login user
    @PostMapping("/login")
    public ResponseEntity<?> login(
            @RequestBody(required = false) Map<String, String> request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {

        if (request == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Email and password are required"));
        }

        String email = request.get("email");
        String password = request.get("password");

        if (email == null || email.isBlank()
                || password == null || password.isBlank()) {

            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Please enter email and password"));
        }

        String normalizedEmail = email.trim().toLowerCase();

        try {

            // Verify the user's email and password
            Authentication authentication =
                    authenticationManager.authenticate(
                            new UsernamePasswordAuthenticationToken(
                                    normalizedEmail,
                                    password
                            )
                    );

            // Create and save the login session
            SecurityContext context =
                    SecurityContextHolder.createEmptyContext();

            context.setAuthentication(authentication);

            SecurityContextHolder.setContext(context);

            securityContextRepository.saveContext(
                    context,
                    httpRequest,
                    httpResponse
            );

            // Get the user's details
            User user = userRepository.findByEmail(normalizedEmail)
                    .orElseThrow();

            log.info("User logged in successfully: {}", normalizedEmail);

            return ResponseEntity.ok(Map.of(
                    "message", "Login successful",
                    "user", Map.of(
                            "id", user.getId(),
                            "fullName", user.getFullName() != null
                                    ? user.getFullName() : "",
                            "email", user.getEmail(),
                            "role", user.getRole(),
                            "theme", user.getTheme() != null ? user.getTheme() : "Light",
                            "preferredLanguage", user.getPreferredLanguage() != null ? user.getPreferredLanguage() : "en",
                            "subscriptionPlan", user.getSubscriptionPlan() != null ? user.getSubscriptionPlan() : "FREE",
                            "subscriptionStatus", user.getSubscriptionStatus() != null ? user.getSubscriptionStatus() : "ACTIVE"
                    )
            ));

        } catch (AuthenticationException e) {

            SecurityContextHolder.clearContext();

            log.warn("Login failed: {}", e.getClass().getSimpleName());

            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Invalid email or password"));
        }
    }

    // Send OTP to reset a forgotten password
    @PostMapping("/forgot-password/send-otp")
    public ResponseEntity<?> sendForgotPasswordOtp(
            @RequestBody(required = false) Map<String, String> request) {

        String email = request != null ? request.get("email") : null;
        if (email == null || email.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Please enter your registered email address"));
        }

        String normalizedEmail = email.trim().toLowerCase();
        if (userRepository.findByEmail(normalizedEmail).isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "No account found for " + normalizedEmail));
        }

        try {
            otpService.sendOtp(normalizedEmail);
            return ResponseEntity.ok(Map.of("message", "Verification OTP sent to " + normalizedEmail));
        } catch (RuntimeException ex) {
            log.warn("Failed to send forgot-password OTP to {}: {}", normalizedEmail, ex.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("message", "Unable to send OTP email right now. Please try again shortly."));
        }
    }

    // Verify OTP and set a new password
    @PostMapping("/forgot-password/reset")
    public ResponseEntity<?> resetForgotPassword(
            @RequestBody(required = false) Map<String, String> request) {

        if (request == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Request body is required"));
        }

        String email = request.get("email");
        String otp = request.get("otp");
        String newPassword = request.get("newPassword");

        if (email == null || email.isBlank() || otp == null || otp.isBlank()
                || newPassword == null || newPassword.length() < 6) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Email, OTP, and a new password (min 6 characters) are required"));
        }

        String normalizedEmail = email.trim().toLowerCase();
        User user = userRepository.findByEmail(normalizedEmail).orElse(null);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Account not found"));
        }

        try {
            boolean verified = otpService.verifyOtp(normalizedEmail, otp);
            if (!verified) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "Invalid or expired OTP"));
            }
        } catch (IllegalStateException ex) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("message", ex.getMessage()));
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        log.info("Password reset via OTP for {}", normalizedEmail);
        return ResponseEntity.ok(Map.of("message", "Password updated successfully. You can now sign in."));
    }
}
