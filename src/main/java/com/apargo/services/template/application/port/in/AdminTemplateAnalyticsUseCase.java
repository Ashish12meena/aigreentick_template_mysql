package com.apargo.services.template.application.port.in;

import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ApprovalCounts;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ReasonCount;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Template approvals across all organizations (doc 107 §4.4, P4). Same rules as the per-project
 * report (doc 98 §1.2): what counts as submitted, approved or rejected, null before history was
 * recorded.
 */
public interface AdminTemplateAnalyticsUseCase {

    String SORT_SUBMITTED = "submitted";
    Set<String> SORTS = Set.of(SORT_SUBMITTED, "approved", "rejected");

    /**
     * @param organizationId only this organization when not null
     * @param projectId      only this project when not null
     * @param timezone       IANA zone for the days; UTC when null
     * @param sort           {@link #SORTS}; ranks {@code byOrganization}
     * @param descending     largest first when true
     */
    AdminApprovalReport approvals(String period, LocalDate from, LocalDate to, String timezone,
                                  Long organizationId, Long projectId, String sort, boolean descending, int page,
                                  int size);

    /** One organization's figures in the period, from what was recorded. */
    record OrganizationApprovals(long organizationId, long submitted, long approved, long rejected, long failed,
                                 long paused, long disabled, Double approvalRate) {
    }

    record OrganizationPage(List<OrganizationApprovals> items, int page, int size, long totalItems) {
    }

    record AdminApprovalReport(String period, String timezone, LocalDate from, LocalDate to, Long organizationId,
                               Long projectId, ApprovalCounts totals, LocalDate previousFrom, LocalDate previousTo,
                               ApprovalCounts previous, List<ApprovalCounts> series,
                               List<ReasonCount> topRejectionReasons, OrganizationPage byOrganization,
                               Instant asOf) {
    }
}
