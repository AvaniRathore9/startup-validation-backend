package com.mycompany.marketresearch.provider;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.ProviderExecutionStatusDto;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

@Component
public class ProviderExecutionSupport {

    private static final Logger log = LoggerFactory.getLogger(ProviderExecutionSupport.class);

    public ProviderSearchResult executeWithRetry(ProviderType type,
                                                   Supplier<List<UnifiedResearchResultDto>> call) {
        int maxAttempts = 2;
        long backoffMs = 500L;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                List<UnifiedResearchResultDto> items = call.get();
                return new ProviderSearchResult(
                        new ProviderExecutionStatusDto(type.name(), "SUCCESS", items.size(), "OK"),
                        items);
            } catch (HttpClientErrorException ex) {
                HttpStatusCode code = ex.getStatusCode();
                if (code.value() == 401 || code.value() == 403) {
                    return failed(type, "INVALID_API_KEY",
                            type.name() + " API key is invalid or unauthorized (HTTP " + code.value() + ")");
                }
                if (code.value() == 429) {
                    if (attempt < maxAttempts) {
                        sleep(backoffMs);
                        backoffMs *= 2;
                        continue;
                    }
                    return failed(type, "RATE_LIMITED",
                            type.name() + " rate limit or quota exceeded (HTTP 429)");
                }
                return failed(type, "FAILED", type.name() + " client error: HTTP " + code.value());
            } catch (HttpServerErrorException ex) {
                if (attempt < maxAttempts) {
                    sleep(backoffMs);
                    backoffMs *= 2;
                    continue;
                }
                return failed(type, "FAILED",
                        type.name() + " upstream server error: HTTP " + ex.getStatusCode().value());
            } catch (ResourceAccessException ex) {
                log.warn("{} connection/timeout error: {}", type.name(), ex.getMessage());
                return failed(type, "TIMEOUT_OR_UNREACHABLE",
                        type.name() + " request timed out or host is unreachable");
            } catch (RestClientException ex) {
                log.warn("{} REST error: {}", type.name(), ex.getMessage());
                return failed(type, "FAILED", type.name() + " request failed: " + ex.getMessage());
            } catch (Exception ex) {
                log.error("{} unexpected error: {}", type.name(), ex.getMessage(), ex);
                return failed(type, "FAILED", type.name() + " failed: " + ex.getMessage());
            }
        }
        return failed(type, "FAILED", type.name() + " failed after retries");
    }

    public ProviderSearchResult skipped(ProviderType type, String status, String message) {
        return new ProviderSearchResult(
                new ProviderExecutionStatusDto(type.name(), status, 0, message),
                List.of());
    }

    public ProviderSearchResult failed(ProviderType type, String status, String message) {
        return new ProviderSearchResult(
                new ProviderExecutionStatusDto(type.name(), status, 0, message),
                List.of());
    }

    public String buildQueryString(MarketResearchSearchRequest request) {
        List<String> parts = new ArrayList<>();
        if (request.getIdea() != null && !request.getIdea().isBlank()) {
            parts.add(request.getIdea().trim());
        }
        if (request.getKeywords() != null) {
            for (String kw : request.getKeywords()) {
                if (kw != null && !kw.isBlank()) {
                    parts.add(kw.trim());
                }
            }
        }
        return String.join(" ", parts);
    }

    public int safeLimit(Integer requested, int defaultLimit, int maxLimit) {
        if (requested == null) return defaultLimit;
        return Math.min(Math.max(requested, 1), maxLimit);
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
