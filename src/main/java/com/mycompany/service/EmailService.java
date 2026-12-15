
package com.mycompany.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class EmailService {

    private final JavaMailSender mailSender;
    private final String fromEmail;

    public EmailService(JavaMailSender mailSender,
                        @Value("${spring.mail.username}") String fromEmail) {
        this.mailSender = mailSender;
        this.fromEmail = fromEmail;
    }

    public void sendOtpEmail(String email, String otp) {
        String body = "Hello!\n\n"
                + "Your FirstCheck verification OTP is: " + otp
                + "\n\nThis OTP is valid for 5 minutes."
                + "\nYou have a maximum of 3 incorrect attempts."
                + "\n\nPlease do not share this OTP with anyone.";

        sendSimpleEmail(email, "FirstCheck - Email Verification OTP", body);
    }

    public void testEmail(String email) {
        sendSimpleEmail(email, "FirstCheck Email Test",
                "Your FirstCheck email configuration is working!");
    }

    public void sendCustomEmail(String to, String subject, String body) {
        sendSimpleEmail(to, subject, body);
    }

    private void sendSimpleEmail(String to, String subject, String body) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromEmail);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        mailSender.send(message);
    }
}
