package com.apargo.services.template.application.port.in;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Template approvals over a period (doc 98 task 2.5), from {@code template_status_history}.
 */
public interface TemplateApprovalAnalyticsUseCase {

    /** @param timezone IANA zone for the days; UTC when null */
    ApprovalReport approvals(Long projectId, String period, LocalDate from, LocalDate to, String timezone);

    /**
     * Counts over a stretch or a day; every field null when it starts before {@code countingSince}.
     *
     * @param submitted    sent to Meta for review: new submissions and edits sent back for review
     * @param approved     Meta approved
     * @param rejected     Meta rejected after review
     * @param failed       Meta refused the request itself (not a review decision)
     * @param paused       Meta paused (quality)
     * @param disabled     Meta disabled
     * @param approvalRate approved ÷ (approved + rejected) × 100, one decimal; null when neither
     */
    record ApprovalCounts(LocalDate date, Long submitted, Long approved, Long rejected, Long failed, Long paused,
                          Long disabled, Double approvalRate) {
    }

    /** A rejection reason as Meta gave it, and how often. */
    record ReasonCount(String reason, long count) {
    }

    /**
     * A quality or category change.
     *
     * @param templateName null when the template has since been deleted
     */
    record TemplateChange(Instant changedAt, long templateId, String templateName, String language,
                          String changeType, String valueBefore, String valueAfter) {
    }

    record ApprovalReport(String period, String timezone, LocalDate from, LocalDate to, LocalDate countingSince,
                          ApprovalCounts totals, LocalDate previousFrom, LocalDate previousTo,
                          ApprovalCounts previous, List<ApprovalCounts> series, List<ReasonCount> rejectionReasons,
                          List<TemplateChange> qualityChanges, List<TemplateChange> categoryChanges, Instant asOf) {
    }
}
