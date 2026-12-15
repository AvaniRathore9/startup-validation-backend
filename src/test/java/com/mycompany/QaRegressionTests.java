package com.mycompany;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;

import com.mycompany.Repository.UserRepository;
import com.mycompany.controller.UserController;
import com.mycompany.entity.User;
import com.mycompany.service.UserService;

@SpringBootTest
@Transactional
class QaRegressionTests {

    @Autowired
    private UserService userService;

    @Autowired
    private UserController userController;

    @Autowired
    private UserRepository userRepository;

    @Test
    void registrationSanitizesMassAssignedFieldsAndValidatesInputs() {
        User badEmail = new User();
        badEmail.setFullName("Test User");
        badEmail.setEmail("bad");
        badEmail.setPassword("secret123");
        assertThrows(IllegalArgumentException.class, () -> userService.registerUser(badEmail));

        User shortPw = new User();
        shortPw.setFullName("Test User");
        shortPw.setEmail("valid-" + System.nanoTime() + "@example.com");
        shortPw.setPassword("123");
        assertThrows(IllegalArgumentException.class, () -> userService.registerUser(shortPw));

        User tampered = new User();
        tampered.setFullName("Normal Founder");
        tampered.setEmail("qa-safe-" + System.nanoTime() + "@example.com");
        tampered.setPassword("secret123");
        tampered.setRole("ADMIN");
        tampered.setSubscriptionPlan("PREMIUM");
        tampered.setActive(false);

        User saved = userService.registerUser(tampered);
        assertEquals("USER", saved.getRole());
        assertEquals("FREE", saved.getSubscriptionPlan());
        assertEquals("ACTIVE", saved.getSubscriptionStatus());
        assertTrue(Boolean.TRUE.equals(saved.getActive()));
    }

    @Test
    void premiumSelfActivationIsBlockedAsComingSoonAndPhotoIsValidated() {
        User user = new User();
        user.setFullName("QA User");
        user.setEmail("qa-prem-" + System.nanoTime() + "@example.com");
        user.setPassword("secret123");
        user = userService.registerUser(user);

        var auth = new UsernamePasswordAuthenticationToken(user.getEmail(), "n/a", List.of());

        var premResp = userController.activatePremium(Map.of(), auth);
        assertEquals(501, premResp.getStatusCode().value());

        User reloaded = userRepository.findById(user.getId()).orElseThrow();
        assertEquals("FREE", reloaded.getSubscriptionPlan());

        var badPhotoResp = userController.updateMyProfile(
                Map.of("profilePhoto", "javascript:alert(1)"), auth);
        assertEquals(400, badPhotoResp.getStatusCode().value());
    }
}
