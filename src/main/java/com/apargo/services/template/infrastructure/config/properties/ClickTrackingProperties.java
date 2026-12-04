package com.apargo.services.template.infrastructure.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * Click tracking on URL buttons (doc 84) — bound to {@code click-tracking.*}.
 */
@Data
@ConfigurationProperties(prefix = "click-tracking")
public class ClickTrackingProperties {

    /**
     * The short-link service's public base, e.g. {@code https://go.example.com}: must equal its
     * {@code SHORT_LINK_BASE_URL}. A tracked button's url has to be exactly
     * {@code <this>/s/<shortCode>/{{1}}}.
     *
     * <p>Blank (the default until the domain is chosen) checks only the path,
     * {@code …/s/<shortCode>/{{1}}}, and accepts any host.
     */
    private String shortLinkBaseUrl = "";

    /** The base without a trailing slash, or "" when not configured. */
    public String normalizedBase() {
        if (shortLinkBaseUrl == null) {
            return "";
        }
        String base = shortLinkBaseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }
}
