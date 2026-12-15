
package com.mycompany.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import com.mycompany.entity.User;
import com.mycompany.service.UserService;
import com.mycompany.Repository.UserRepository;
import com.mycompany.service.SubscriptionEntitlementService;

@RestController
@RequestMapping("/api/users")
@CrossOrigin(
    origins = {
        "http://localhost:5173",
        "http://127.0.0.1:5173"
    },
    allowCredentials = "true"
)
public class UserController {

    private final UserService userService;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SubscriptionEntitlementService entitlementService;

    public UserController(
            UserService userService,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            SubscriptionEntitlementService entitlementService) {

        this.userService = userService;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.entitlementService = entitlementService;
    }

    // USER REGISTRATION
    @PostMapping("/register")
    public ResponseEntity<?> registerUser(
            @RequestBody(required = false) User user) {

        try {
            User savedUser = userService.registerUser(user);

            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(Map.of(
                        "message", "Registration successful",
                        "user", getUserDetails(savedUser)
                    ));

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", e.getMessage()));
        }
    }

    // GET LOGGED-IN USER PROFILE
    @GetMapping("/me")
    public ResponseEntity<?> getMyProfile(
            Authentication authentication) {

        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        User user = userRepository.findByEmail(
                authentication.getName()
        ).orElse(null);

        if (user == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "User not found"));
        }

        return ResponseEntity.ok(
                Map.of(
                    "message", "Profile fetched successfully",
                    "user", getUserDetails(user)
                )
        );
    }

    // UPDATE LOGGED-IN USER PROFILE & SETTINGS
    @PutMapping("/me")
    public ResponseEntity<?> updateMyProfile(
            @RequestBody(required = false) Map<String, Object> request,
            Authentication authentication) {

        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        if (request == null || request.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Profile details are required"));
        }

        User user = userRepository.findByEmail(
                authentication.getName()
        ).orElse(null);

        if (user == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "User not found"));
        }

        if (request.containsKey("fullName")) {
            Object rawName = request.get("fullName");
            String fullName = rawName != null ? rawName.toString().trim() : "";
            if (fullName.isBlank()) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "Full name is required"));
            }
            user.setFullName(fullName);
        }

        if (request.containsKey("phone")) {
            Object rawPhone = request.get("phone");
            user.setPhone(rawPhone != null ? rawPhone.toString().trim() : "");
        }

        if (request.containsKey("bio")) {
            Object rawBio = request.get("bio");
            user.setBio(rawBio != null ? rawBio.toString().trim() : "");
        }

        if (request.containsKey("profilePhoto")) {
            Object rawPhoto = request.get("profilePhoto");
            String photo = rawPhoto != null ? rawPhoto.toString().trim() : "";
            if (!photo.isEmpty()) {
                if (!photo.startsWith("data:image/")) {
                    return ResponseEntity.badRequest()
                            .body(Map.of("message", "Profile photo must be a valid image data URL"));
                }
                if (photo.length() > 2_000_000) {
                    return ResponseEntity.badRequest()
                            .body(Map.of("message", "Profile photo exceeds 1.5 MB limit"));
                }
            }
            user.setProfilePhoto(photo);
        }

        if (request.containsKey("notificationsEnabled")) {
            Object rawNotif = request.get("notificationsEnabled");
            user.setNotificationsEnabled(Boolean.parseBoolean(String.valueOf(rawNotif)));
        }

        if (request.containsKey("theme")) {
            Object rawTheme = request.get("theme");
            String theme = rawTheme != null ? rawTheme.toString().trim() : "Light";
            user.setTheme("Dark".equalsIgnoreCase(theme) ? "Dark" : "Light");
        }

        if (request.containsKey("preferredLanguage")) {
            Object rawLang = request.get("preferredLanguage");
            String lang = rawLang != null ? rawLang.toString().trim().toLowerCase() : "en";
            if (!lang.matches("[a-z]{2,5}(-[a-z]{2})?")) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "Invalid language code"));
            }
            user.setPreferredLanguage(lang);
        }

        User updatedUser = userRepository.save(user);

        return ResponseEntity.ok(
                Map.of(
                    "message", "Profile updated successfully",
                    "user", getUserDetails(updatedUser)
                )
        );
    }

    // CHANGE PASSWORD
    @PostMapping("/change-password")
    public ResponseEntity<?> changePassword(
            @RequestBody(required = false) Map<String, String> request,
            Authentication authentication) {

        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        if (request == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Current password and new password are required"));
        }

        String currentPassword = request.get("currentPassword");
        String newPassword = request.get("newPassword");

        if (currentPassword == null || currentPassword.isBlank()
                || newPassword == null || newPassword.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Current password and new password are required"));
        }

        if (newPassword.length() < 6) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "New password must be at least 6 characters"));
        }

        User user = userRepository.findByEmail(authentication.getName()).orElse(null);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "User not found"));
        }

        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Current password is incorrect"));
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        return ResponseEntity.ok(Map.of("message", "Password updated successfully"));
    }

    // GET CURRENT SUBSCRIPTION USAGE & LIMITS
    @GetMapping("/subscription/usage")
    public ResponseEntity<?> getSubscriptionUsage(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }
        User user = userRepository.findByEmail(authentication.getName()).orElse(null);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "User not found"));
        }
        return ResponseEntity.ok(entitlementService.getUsageSummary(user));
    }

    // PREMIUM UPGRADE COMING SOON (NO LIVE PAYMENT GATEWAY YET)
    @PostMapping("/subscription/activate-premium")
    public ResponseEntity<?> activatePremium(
            @RequestBody(required = false) Map<String, String> request,
            Authentication authentication) {

        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                .body(Map.of(
                        "code", "COMING_SOON",
                        "message", "Premium plan upgrades are coming soon. Online payment gateway is not active yet."
                ));
    }

    // SAFE USER DETAILS (NO PASSWORD)
    private Map<String, Object> getUserDetails(User user) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("id", user.getId());
        details.put("fullName", user.getFullName() != null ? user.getFullName() : "");
        details.put("email", user.getEmail());
        details.put("role", user.getRole() != null ? user.getRole() : "USER");
        details.put("profilePhoto", user.getProfilePhoto() != null ? user.getProfilePhoto() : "");
        details.put("phone", user.getPhone() != null ? user.getPhone() : "");
        details.put("bio", user.getBio() != null ? user.getBio() : "");
        details.put("notificationsEnabled", user.getNotificationsEnabled() != null ? user.getNotificationsEnabled() : true);
        details.put("theme", user.getTheme() != null ? user.getTheme() : "Light");
        details.put("preferredLanguage", user.getPreferredLanguage() != null ? user.getPreferredLanguage() : "en");
        details.put("subscriptionPlan", user.getSubscriptionPlan() != null ? user.getSubscriptionPlan() : "FREE");
        details.put("subscriptionStatus", user.getSubscriptionStatus() != null ? user.getSubscriptionStatus() : "ACTIVE");
        return details;
    }
}
