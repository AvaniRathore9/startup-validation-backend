package com.mycompany.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.mycompany.Repository.SubscriptionPlanRepository;
import com.mycompany.Repository.UserRepository;
import com.mycompany.entity.SubscriptionPlan;
import com.mycompany.entity.User;

@Component
public class AdminBootstrapConfig implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapConfig.class);

    private final UserRepository userRepository;
    private final SubscriptionPlanRepository planRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminEmail;
    private final String adminPassword;

    public AdminBootstrapConfig(UserRepository userRepository,
                                SubscriptionPlanRepository planRepository,
                                PasswordEncoder passwordEncoder,
                                @Value("${firstcheck.admin.email:avanidmrathore10@gmail.com}") String adminEmail,
                                @Value("${firstcheck.admin.password:}") String adminPassword) {
        this.userRepository = userRepository;
        this.planRepository = planRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            seedPlansAndAdmin();
        } catch (Exception ex) {
            log.warn("Skipped startup plan/admin bootstrap due to transient database error: {}", ex.getMessage());
        }
    }

    private void seedPlansAndAdmin() {
        if (planRepository.findByCode("FREE").isEmpty()) {
            SubscriptionPlan free = new SubscriptionPlan();
            free.setCode("FREE");
            free.setName("Free Plan");
            free.setMonthlyPriceInr(0);
            free.setIdeaLimit(3);
            free.setReportLimit(5);
            free.setFeatures("3 idea validations, Basic market research, OpenStreetMap competitor discovery");
            free.setActive(true);
            planRepository.save(free);
        }

        if (planRepository.findByCode("PREMIUM").isEmpty()) {
            SubscriptionPlan premium = new SubscriptionPlan();
            premium.setCode("PREMIUM");
            premium.setName("Premium Plan");
            premium.setMonthlyPriceInr(499);
            premium.setIdeaLimit(100);
            premium.setReportLimit(200);
            premium.setFeatures("Unlimited validations, Detailed 14-section BI reports, PDF exports, Priority support");
            premium.setActive(true);
            planRepository.save(premium);
        }

        String targetEmail = adminEmail.trim().toLowerCase();
        userRepository.findByEmail("admin@firstcheck.in").ifPresent(legacyAdmin -> {
            if ("ADMIN".equalsIgnoreCase(legacyAdmin.getRole())
                    && !targetEmail.equals(legacyAdmin.getEmail())
                    && userRepository.findByEmail(targetEmail).isEmpty()) {
                legacyAdmin.setEmail(targetEmail);
                userRepository.save(legacyAdmin);
            }
        });

        boolean anyAdminExists = userRepository.findAll().stream()
                .anyMatch(u -> "ADMIN".equalsIgnoreCase(u.getRole()));
        boolean adminPasswordConfigured = adminPassword != null && !adminPassword.isBlank();
        if (!anyAdminExists && userRepository.findByEmail(targetEmail).isEmpty()) {
            if (!adminPasswordConfigured) {
                log.warn("No admin account exists and FIRSTCHECK_ADMIN_PASSWORD is not set. "
                        + "Skipping admin bootstrap; set firstcheck.admin.password to create one.");
                return;
            }
            User admin = new User();
            admin.setFullName("FirstCheck Admin");
            admin.setEmail(targetEmail);
            admin.setPassword(passwordEncoder.encode(adminPassword));
            admin.setRole("ADMIN");
            admin.setActive(true);
            admin.setSubscriptionPlan("PREMIUM");
            admin.setSubscriptionStatus("ACTIVE");
            userRepository.save(admin);
        }
    }
}
