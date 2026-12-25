package com.apargo.services.template.api.response.analytics;

import com.apargo.services.template.api.response.common.PageResponse;
import com.apargo.services.template.api.response.common.Pagination;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.AdminApprovalReport;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.OrganizationApprovals;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.ProjectApprovals;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.RankedPage;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ApprovalCounts;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ReasonCount;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** {@code GET /api/v1/system/analytics/template-approvals} (doc 107 §4.4). */
@Schema(name = "AdminAnalyticsTemplateApprovalsResponse",
        description = "Template submissions and Meta's decisions across all organizations")
public record AdminTemplateApprovalsResponse(
        @Schema(description = "TODAY, 7D, 30D, 90D or CUSTOM", example = "30D") String period,
        @Schema(description = "The zone the days are in, as sent (UTC when not sent)", example = "Asia/Kolkata")
        String timezone,
        LocalDate from,
        LocalDate to,
        @Schema(description = "The organization filter, as sent; null = all organizations", example = "5")
        Long organizationId,
        @Schema(description = "The project filter, as sent; null = all projects", example = "798")
        Long projectId,
        @Schema(description = "Fields null when the period starts before history was recorded")
        ApprovalCounts totals,
        TemplateApprovalsResponse.Comparison comparison,
        @Schema(description = "Every day of the period; fields null before history was recorded")
        List<ApprovalCounts> series,
        @Schema(description = "Meta's reasons for rejections in the period, most frequent first, at most 10")
        List<ReasonCount> topRejectionReasons,
        @Schema(description = "Organizations with a status change in the period, ranked by sort")
        PageResponse<OrganizationApprovals> byOrganization,
        @Schema(description = "Organization reports with groupBy=project, instead of byOrganization: projects with "
                + "a status change in the period, ranked by sort")
        PageResponse<ProjectApprovals> byProject,
        Instant asOf) {

    public static AdminTemplateApprovalsResponse of(AdminApprovalReport r) {
        return new AdminTemplateApprovalsResponse(r.period(), r.timezone(), r.from(), r.to(), r.organizationId(),
                r.projectId(), r.totals(), TemplateApprovalsResponse.comparison(r.totals(), r.previousFrom(), r.previousTo(),
                r.previous()),
                r.series(), r.topRejectionReasons(), page(r.byOrganization()), page(r.byProject()), r.asOf());
    }

    /** Null (left out) for the list that was not asked for. */
    private static <T> PageResponse<T> page(RankedPage<T> p) {
        if (p == null) {
            return null;
        }
        int totalPages = p.totalItems() == 0 ? 0 : (int) ((p.totalItems() + p.size() - 1) / p.size());
        return new PageResponse<>(p.items(), new Pagination(p.page(), p.size(), p.totalItems(), totalPages,
                p.page() + 1 < totalPages, p.page() > 0));
    }
}
