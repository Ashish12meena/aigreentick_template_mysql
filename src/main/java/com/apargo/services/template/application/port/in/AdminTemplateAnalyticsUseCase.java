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

    /** Which list is ranked: {@code byOrganization} or {@code byProject}. */
    enum Ranking {
        ORGANIZATION, PROJECT
    }

    /**
     * @param timezone   IANA zone for the days; UTC when null
     * @param scope      whose templates
     * @param ranking    the list to return
     * @param sort       {@link #SORTS}; orders the ranking
     * @param descending largest first when true
     */
    AdminApprovalReport approvals(String period, LocalDate from, LocalDate to, String timezone,
                                  ReportScope scope, Ranking ranking, String sort, boolean descending,
                                  int page, int size);

    /** One organization's figures in the period, from what was recorded. */
    record OrganizationApprovals(long organizationId, long submitted, long approved, long rejected, long failed,
                                 long paused, long disabled, Double approvalRate) {
    }

    /** One project's figures in the period, from what was recorded. */
    record ProjectApprovals(long projectId, long organizationId, long submitted, long approved, long rejected,
                            long failed, long paused, long disabled, Double approvalRate) {
    }

    record RankedPage<T>(List<T> items, int page, int size, long totalItems) {
    }

    /** {@code byOrganization} is null when projects were ranked, {@code byProject} otherwise. */
    record AdminApprovalReport(String period, String timezone, LocalDate from, LocalDate to, Long organizationId,
                               Long projectId, ApprovalCounts totals, LocalDate previousFrom, LocalDate previousTo,
                               ApprovalCounts previous, List<ApprovalCounts> series,
                               List<ReasonCount> topRejectionReasons, RankedPage<OrganizationApprovals> byOrganization,
                               RankedPage<ProjectApprovals> byProject,
                               Instant asOf) {
    }
}
