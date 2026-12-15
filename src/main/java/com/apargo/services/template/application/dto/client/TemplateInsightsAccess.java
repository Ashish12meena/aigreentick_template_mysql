package com.apargo.services.template.application.dto.client;

import java.time.Instant;

/**
 * What reading Meta's template figures needs to know about a WABA (doc 98 task 5.2).
 *
 * @param wabaAccountId waba-service's id of the WABA, the one its template-insights opt-in takes
 * @param accessToken   Meta token. A secret
 * @param enabledAt     when insights were switched on; null = not switched on
 * @param currency      the currency of Meta's cost figures; null when not known
 */
public record TemplateInsightsAccess(Long wabaAccountId, String accessToken, Instant enabledAt, String currency) {

    /** Without the token, so it never reaches a log. */
    @Override
    public String toString() {
        return "TemplateInsightsAccess(wabaAccountId=" + wabaAccountId + ", enabledAt=" + enabledAt
                + ", currency=" + currency + ", accessToken=***)";
    }
}
