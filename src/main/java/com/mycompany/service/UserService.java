package com.mycompany.service;

import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.mycompany.Repository.UserRepository;
import com.mycompany.entity.User;

@Service
public class UserService {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public User registerUser(User user) {
        if (user == null) {
            throw new IllegalArgumentException("User details are required");
        }
        String fullName = user.getFullName() != null ? user.getFullName().trim() : "";
        if (fullName.isBlank()) {
            throw new IllegalArgumentException("Full name is required");
        }
        if (user.getEmail() == null || user.getEmail().isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        String normalizedEmail = user.getEmail().trim().toLowerCase(Locale.ROOT);
        if (!EMAIL_PATTERN.matcher(normalizedEmail).matches()) {
            throw new IllegalArgumentException("Please enter a valid email address");
        }
        if (user.getPassword() == null || user.getPassword().length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters");
        }
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new IllegalArgumentException("Email is already registered");
        }

        // Construct a sanitized entity so callers cannot mass-assign privileged fields
        User sanitized = new User();
        sanitized.setFullName(fullName);
        sanitized.setEmail(normalizedEmail);
        sanitized.setPassword(passwordEncoder.encode(user.getPassword()));
        sanitized.setRole("USER");
        sanitized.setActive(true);
        sanitized.setSubscriptionPlan("FREE");
        sanitized.setSubscriptionStatus("ACTIVE");
        sanitized.setNotificationsEnabled(true);
        sanitized.setTheme("Light");

        return userRepository.save(sanitized);
    }
}
