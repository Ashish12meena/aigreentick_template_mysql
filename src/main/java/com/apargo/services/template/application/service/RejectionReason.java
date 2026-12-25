package com.apargo.services.template.application.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A stored rejection reason split as it was put together ({@code TemplateMetaEventService}): Meta's code, then
 * its detail. Text without a code is the reason as a whole.
 *
 * @param detail null when Meta gave none
 */
record RejectionReason(String reason, String detail) {

    private static final Pattern CODE_AND_DETAIL = Pattern.compile("([A-Z][A-Z0-9_]*): (.+)", Pattern.DOTALL);

    static RejectionReason of(String stored) {
        if (stored == null || stored.isBlank()) {
            return new RejectionReason(TemplateApprovalAnalyticsService.NO_REASON, null);
        }
        Matcher parts = CODE_AND_DETAIL.matcher(stored.trim());
        return parts.matches() ? new RejectionReason(parts.group(1), parts.group(2).trim())
                : new RejectionReason(stored.trim(), null);
    }
}
