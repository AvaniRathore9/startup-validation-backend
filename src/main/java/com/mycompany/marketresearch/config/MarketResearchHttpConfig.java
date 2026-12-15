package com.mycompany.marketresearch.config;

import java.net.http.HttpClient;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class MarketResearchHttpConfig {

    @Bean
    public RestClient marketResearchRestClient() {
        return buildRestClient(Duration.ofSeconds(5), Duration.ofSeconds(10));
    }

    @Bean
    public RestClient overpassRestClient() {
        return buildRestClient(Duration.ofSeconds(3), Duration.ofSeconds(5));
    }

    @Bean
    public RestClient fastLiveRestClient() {
        return buildRestClient(Duration.ofSeconds(3), Duration.ofSeconds(4));
    }

    private RestClient buildRestClient(Duration connectTimeout, Duration readTimeout) {
        HttpClient.Builder clientBuilder = HttpClient.newBuilder()
                .connectTimeout(connectTimeout);

        SSLContext sslContext = createWindowsAwareSslContext();
        if (sslContext != null) {
            clientBuilder.sslContext(sslContext);
        }

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(clientBuilder.build());
        requestFactory.setReadTimeout(readTimeout);

        return RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader(HttpHeaders.USER_AGENT,
                        "FirstCheck-MarketResearch/1.0 (contact: Firstcheck.idea01@gmail.com)")
                .build();
    }

    private SSLContext createWindowsAwareSslContext() {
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
            sslContext.init(null, new TrustManager[] { new CompositeTrustManager(trustManagers) }, null);
            return sslContext;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize SSLContext for market research HTTP client", e);
        }
    }

    private void addTrustManagers(List<X509TrustManager> target, KeyStore keyStore) throws Exception {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(keyStore);
        for (TrustManager tm : tmf.getTrustManagers()) {
            if (tm instanceof X509TrustManager x509) {
                target.add(x509);
            }
        }
    }

    private static final class CompositeTrustManager implements X509TrustManager {
        private final List<X509TrustManager> delegates;

        private CompositeTrustManager(List<X509TrustManager> delegates) {
            this.delegates = delegates;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            checkAny(tm -> tm.checkClientTrusted(chain, authType));
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            checkAny(tm -> tm.checkServerTrusted(chain, authType));
        }

        private void checkAny(TrustCheck check) throws CertificateException {
            CertificateException last = null;
            for (X509TrustManager delegate : delegates) {
                try {
                    check.verify(delegate);
                    return;
                } catch (CertificateException ex) {
                    last = ex;
                }
            }
            throw last != null ? last : new CertificateException("Untrusted certificate");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return delegates.stream()
                    .flatMap(tm -> Arrays.stream(tm.getAcceptedIssuers()))
                    .toArray(X509Certificate[]::new);
        }

        @FunctionalInterface
        private interface TrustCheck {
            void verify(X509TrustManager tm) throws CertificateException;
        }
    }
}
