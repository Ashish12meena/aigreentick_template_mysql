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

    /** Every rejection in {@code [from, to)}, newest first, with its template as it is now. */
    List<Rejection> rejections(ReportScope scope, Instant from, Instant to);

    /**
     * The template fields are null when the template row is gone.
     *
     * @param reason      as stored: Meta's code, then ": " and its detail when it gave one
     * @param submittedAt when it was last sent for review before this rejection; null when that was not recorded
     */
    record Rejection(long templateId, String templateName, String category, String language, Long organizationId,
                     long projectId, String reason, Instant submittedAt, Instant rejectedAt) {
    }
}
