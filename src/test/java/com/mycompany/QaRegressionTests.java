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
import com.mycompany.controller.AdminController;
import com.mycompany.controller.TranslationController;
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
    private AdminController adminController;

    @Autowired
    private TranslationController translationController;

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

    @Test
    @SuppressWarnings("unchecked")
    void adminUserListAndDashboardExcludeAdmins() {
        User admin = new User();
        admin.setFullName("QA Admin");
        admin.setEmail("qa-admin-" + System.nanoTime() + "@example.com");
        admin.setPassword("secret123");
        admin.setRole("ADMIN");
        admin.setActive(true);
        admin.setSubscriptionPlan("PREMIUM");
        admin.setSubscriptionStatus("ACTIVE");
        admin = userRepository.save(admin);

        User member = new User();
        member.setFullName("QA Member");
        member.setEmail("qa-member-" + System.nanoTime() + "@example.com");
        member.setPassword("secret123");
        member = userService.registerUser(member);

        var adminAuth = new UsernamePasswordAuthenticationToken(admin.getEmail(), "n/a", List.of());

        var listResp = adminController.listUsers(null, null, adminAuth);
        assertEquals(200, listResp.getStatusCode().value());
        List<Map<String, Object>> listed = (List<Map<String, Object>>) listResp.getBody();
        assertNotNull(listed);
        String adminEmail = admin.getEmail();
        String memberEmail = member.getEmail();
        assertTrue(listed.stream().noneMatch(u -> "ADMIN".equalsIgnoreCase(String.valueOf(u.get("role")))));
        assertTrue(listed.stream().noneMatch(u -> adminEmail.equals(u.get("email"))));
        assertTrue(listed.stream().anyMatch(u -> memberEmail.equals(u.get("email"))));

        var dashResp = adminController.getDashboard(adminAuth);
        assertEquals(200, dashResp.getStatusCode().value());
        Map<String, Object> dash = (Map<String, Object>) dashResp.getBody();
        assertNotNull(dash);
        assertEquals(listed.size(), ((Number) dash.get("totalUsers")).intValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    void translationLanguagesAndUserPreferredLanguageWorkCleanly() {
        var langsResp = translationController.listSupportedLanguages();
        assertEquals(200, langsResp.getStatusCode().value());
        List<Map<String, String>> langs = langsResp.getBody();
        assertNotNull(langs);
        assertTrue(langs.stream().anyMatch(l -> "hi".equals(l.get("code"))));
        assertTrue(langs.stream().anyMatch(l -> "en".equals(l.get("code"))));

        var enBypass = translationController.translateBatch(Map.of(
                "targetLang", "en",
                "texts", List.of("Overview")));
        assertEquals(200, enBypass.getStatusCode().value());
        assertEquals("en", enBypass.getBody().get("targetLang"));

        User user = new User();
        user.setFullName("Lang User");
        user.setEmail("qa-lang-" + System.nanoTime() + "@example.com");
        user.setPassword("secret123");
        user = userService.registerUser(user);
        var auth = new UsernamePasswordAuthenticationToken(user.getEmail(), "n/a", List.of());

        var badLangResp = userController.updateMyProfile(Map.of("preferredLanguage", "bad lang!!"), auth);
        assertEquals(400, badLangResp.getStatusCode().value());

        var okLangResp = userController.updateMyProfile(Map.of("preferredLanguage", "hi"), auth);
        assertEquals(200, okLangResp.getStatusCode().value());
        Map<String, Object> okBody = (Map<String, Object>) okLangResp.getBody();
        assertNotNull(okBody);
        Map<String, Object> updatedUser = (Map<String, Object>) okBody.get("user");
        assertEquals("hi", updatedUser.get("preferredLanguage"));
    }
}
