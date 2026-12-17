package com.apargo.services.template.application.port.out;

import java.time.Instant;
import java.util.List;

/**
 * Template status changes across all organizations (doc 107, P4), for the system view.
 */
public interface AdminTemplateAnalyticsPort {

    /**
     * Every STATUS change in {@code [from, to)}, oldest first ({@code idx_type_changed}).
     *
     * @param organizationId only this organization when not null; null = every organization
     */
    List<StatusChange> statusChanges(Long organizationId, Instant from, Instant to);

    /**
     * @param organizationId the template's organization; null when the template row is gone
     * @param reason         Meta's reason, read for rejections only (null otherwise)
     */
    record StatusChange(Long organizationId, Instant changedAt, String valueBefore, String valueAfter,
                        String reason) {
    }
}
