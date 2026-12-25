package com.apargo.services.template.api.v1.admin;

import com.apargo.services.template.api.response.analytics.AdminTemplateApprovalsResponse;
import com.apargo.services.template.api.response.common.ApiEnvelope;
import com.apargo.services.template.api.response.common.Responses;
import com.apargo.services.template.api.validation.OneOf;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.Ranking;
import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.common.constant.ApiPaths;
import com.apargo.services.template.common.constant.TemplateConstants;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * System analytics the template service owns (doc 107, P4): template approvals across all
 * organizations. No tenant headers. The gateway routes it for system admins only (doc 107 D6).
 */
@Slf4j
@Validated
@RestController
@RequestMapping(ApiPaths.ADMIN_ANALYTICS)
@RequiredArgsConstructor
@Tag(name = "Admin analytics", description = "Template approvals across all organizations")
public class AdminAnalyticsController {

    private final AdminTemplateAnalyticsUseCase approvals;

    @GetMapping("/template-approvals")
    @Operation(summary = "Template approvals across all organizations: submitted, approved, rejected and why",
            description = "The per-project report's figures for every organization together: submitted counts "
                    + "templates sent to Meta for review (new ones, and edits sent back for review); approved, "
                    + "rejected, paused and disabled count Meta's decisions; failed counts requests Meta refused "
                    + "outright (not in approvalRate). approvalRate = approved ÷ (approved + rejected) × 100. "
                    + "topRejectionReasons: Meta's reasons, most frequent first, at most 10. byOrganization: "
                    + "every organization with a status change in the period, ranked by sort (submitted, "
                    + "approved or rejected), paged. Each event counts on the day it was recorded. Days before "
                    + "history was recorded are null (no data), and totals or comparison are null when their "
                    + "stretch starts before then.\n\nPeriod: period=TODAY, 7D, 30D or 90D (default 30D), or "
                    + "from and to (yyyy-MM-dd, both inclusive, at most 92 days; they win over period). "
                    + "timezone: the IANA zone the days are counted in; UTC when not sent; returned as timezone.")
    @ApiResponse(responseCode = "200", description = "Template approvals report")
    @ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: bad period, dates, timezone, sort or paging")
    public ResponseEntity<ApiEnvelope<AdminTemplateApprovalsResponse>> templateApprovals(
            @Parameter(description = "TODAY, 7D, 30D or 90D", example = "30D")
            @RequestParam(required = false) String period,
            @Parameter(description = "Custom first day", example = "2026-12-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "Custom last day", example = "2026-12-17")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "IANA time zone for the days", example = "Asia/Kolkata")
            @RequestParam(required = false) String timezone,
            @Parameter(description = "Only this organization", example = "5")
            @RequestParam(required = false) @Positive Long organizationId,
            @Parameter(description = "Only this project", example = "798")
            @RequestParam(required = false) @Positive Long projectId,
            @Parameter(description = "Ranks byOrganization: submitted, approved or rejected", example = "submitted")
            @RequestParam(defaultValue = AdminTemplateAnalyticsUseCase.SORT_SUBMITTED)
            @OneOf({"submitted", "approved", "rejected"}) String sort,
            @Parameter(description = "asc or desc", example = "desc")
            @RequestParam(defaultValue = TemplateConstants.Defaults.ORDER)
            @OneOf(value = {"asc", "desc"}, ignoreCase = true) String order,
            @Parameter(description = "Page of byOrganization, from 0", example = "0")
            @RequestParam(defaultValue = TemplateConstants.Defaults.PAGE) @Min(0) int page,
            @Parameter(description = "byOrganization page size, 1 to 100", example = "20")
            @RequestParam(defaultValue = TemplateConstants.Defaults.SIZE)
            @Min(1) @Max(TemplateConstants.Defaults.MAX_SIZE) int size) {

        log.info("GET /api/v1/system/analytics/template-approvals period={} from={} to={} organizationId={} "
                        + "projectId={} sort={}", period, from, to, organizationId, projectId, sort);
        return Responses.ok("Template approvals report fetched", AdminTemplateApprovalsResponse.of(
                approvals.approvals(period, from, to, timezone, ReportScope.system(organizationId, projectId),
                        Ranking.ORGANIZATION, sort, !"asc".equalsIgnoreCase(order), page, size)));
    }
}
