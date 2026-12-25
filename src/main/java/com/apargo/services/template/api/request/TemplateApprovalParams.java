package com.apargo.services.template.api.request;

import com.apargo.services.template.api.validation.OneOf;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.AdminApprovalReport;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.ApprovalFilter;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.Ranking;
import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.ReportFile;
import com.apargo.services.template.common.exception.InvalidRequestException;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/** The parameters of the template approvals report and its download, for the system and the organization alike. */
@Schema(name = "TemplateApprovalParams")
public record TemplateApprovalParams(

        @Schema(description = "TODAY, 7D, 30D (default) or 90D", example = "30D")
        String period,

        @Schema(description = "Custom first day", example = "2026-12-01")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate from,

        @Schema(description = "Custom last day", example = "2026-12-17")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate to,

        @Schema(description = "IANA time zone for the days; default UTC", example = "Asia/Kolkata")
        String timezone,

        @Schema(description = "Only this organization", example = "5")
        @Positive
        Long organizationId,

        @Schema(description = "Only this project", example = "798")
        @Positive
        Long projectId,

        @Schema(description = "The list: organization (default) or project", example = "organization")
        @OneOf(value = {"organization", "project"}, ignoreCase = true)
        String groupBy,

        @Schema(description = "The list: submitted (default), approved, rejected, failed, paused, disabled or "
                + "approvalRate. A row without a rate is last in either order", example = "submitted")
        @OneOf({"submitted", "approved", "rejected", "failed", "paused", "disabled", "approvalRate"})
        String sort,

        @Schema(description = "desc (default) or asc", example = "desc")
        @OneOf(value = {"asc", "desc"}, ignoreCase = true)
        String order,

        @Schema(description = "The list: true for rows with a rejection, false for rows without")
        Boolean hasRejected,

        @Schema(description = "The list: true for rows with a request Meta refused outright, false for rows without")
        Boolean hasFailed,

        @Schema(description = "The list: lowest approval rate, 0-100. Rows without a decision are left out",
                example = "0")
        @DecimalMin("0")
        @DecimalMax("100")
        Double minApprovalRate,

        @Schema(description = "The list: highest approval rate, 0-100. Rows without a decision are left out",
                example = "80")
        @DecimalMin("0")
        @DecimalMax("100")
        Double maxApprovalRate) {

    /** An empty value is the default, as it always was on this report. */
    public TemplateApprovalParams {
        groupBy = blankToNull(groupBy);
        sort = blankToNull(sort);
        order = blankToNull(order);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    public AdminApprovalReport report(AdminTemplateAnalyticsUseCase approvals, ReportScope scope, int page, int size) {
        return approvals.approvals(period, from, to, timezone, scope, ranking(), sort, descending(), page, size,
                filter());
    }

    public ReportFile file(TemplateApprovalListUseCase lists, ReportScope scope, String format) {
        return lists.exportApprovals(period, from, to, timezone, scope, ranking(), sort, descending(), filter(),
                format);
    }

    private Ranking ranking() {
        return "project".equalsIgnoreCase(groupBy) ? Ranking.PROJECT : Ranking.ORGANIZATION;
    }

    private boolean descending() {
        return !"asc".equalsIgnoreCase(order);
    }

    private ApprovalFilter filter() {
        if (minApprovalRate != null && maxApprovalRate != null && minApprovalRate > maxApprovalRate) {
            throw new InvalidRequestException("minApprovalRate: must not be above maxApprovalRate");
        }
        return new ApprovalFilter(hasRejected, hasFailed, minApprovalRate, maxApprovalRate);
    }
}
