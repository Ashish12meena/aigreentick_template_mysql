package com.apargo.services.template.application.port.out;

import java.time.Instant;
import java.util.List;

import com.apargo.services.template.application.port.in.ReportScope;

/**
 * Template status changes across all organizations (doc 107, P4), for the system view.
 */
public interface AdminTemplateAnalyticsPort {

    /**
     * Every STATUS change in {@code [from, to)}, oldest first ({@code idx_type_changed}).
     *
     * @param scope whose templates
     */
    List<StatusChange> statusChanges(ReportScope scope, Instant from, Instant to);

    /**
     * @param organizationId the template's organization; null when the template row is gone
     * @param projectId      the project the change was recorded for
     * @param reason         Meta's reason, read for rejections only (null otherwise)
     */
    record StatusChange(Long organizationId, long projectId, Instant changedAt, String valueBefore,
                        String valueAfter, String reason) {
    }
}
