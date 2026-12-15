package com.mycompany.config;

import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * Configures JavaMailSender to trust certificates from the Windows-ROOT store
 * in addition to the default JVM cacerts (needed when local security software
 * such as Avast Mail Shield intercepts outbound TLS connections).
 */
@Configuration
public class MailSslConfig implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName)
            throws BeansException {
        if (bean instanceof JavaMailSenderImpl mailSender) {
            SSLSocketFactory socketFactory = createCompositeSslSocketFactory();
            if (socketFactory != null) {
                mailSender.getJavaMailProperties()
                        .put("mail.smtp.ssl.socketFactory", socketFactory);
            }
        }
        return bean;
    }

    private SSLSocketFactory createCompositeSslSocketFactory() {
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) {
            return null;
        }

        try {
            List<X509TrustManager> trustManagers = new ArrayList<>();
            addTrustManagers(trustManagers, null);

            KeyStore windowsRoot = KeyStore.getInstance("Windows-ROOT");
            windowsRoot.load(null, null);
            addTrustManagers(trustManagers, windowsRoot);

            if (trustManagers.isEmpty()) {
                return null;
            }

            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, new TrustManager[] { new CompositeX509TrustManager(trustManagers) }, null);
            return sslContext.getSocketFactory();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize Windows-ROOT SSLContext for mail", e);
        }
    }

    private void addTrustManagers(List<X509TrustManager> target, KeyStore keyStore) throws Exception {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(keyStore);
        for (TrustManager tm : tmf.getTrustManagers()) {
            if (tm instanceof X509TrustManager x509Tm) {
                target.add(x509Tm);
            }
        }
    }

    private static final class CompositeX509TrustManager implements X509TrustManager {

        @FunctionalInterface
        private interface TrustCheck {
            void check(X509TrustManager trustManager) throws CertificateException;
        }

        private final List<X509TrustManager> delegates;

        private CompositeX509TrustManager(List<X509TrustManager> delegates) {
            this.delegates = delegates;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            checkAny(tm -> tm.checkClientTrusted(chain, authType), "Untrusted client certificate");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            checkAny(tm -> tm.checkServerTrusted(chain, authType), "Untrusted server certificate");
        }

        private void checkAny(TrustCheck check, String fallbackMessage) throws CertificateException {
            CertificateException lastError = null;
            for (X509TrustManager delegate : delegates) {
                try {
                    check.check(delegate);
                    return;
                } catch (CertificateException ex) {
                    lastError = ex;
                }
            }
            throw lastError != null ? lastError : new CertificateException(fallbackMessage);
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return delegates.stream()
                    .flatMap(tm -> Arrays.stream(tm.getAcceptedIssuers()))
                    .toArray(X509Certificate[]::new);
        }
    }
}
