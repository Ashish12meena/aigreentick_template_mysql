package com.apargo.services.template.api.v1;

import com.apargo.services.template.api.response.analytics.TemplateApprovalsResponse;
import com.apargo.services.template.api.response.common.ApiEnvelope;
import com.apargo.services.template.api.response.common.Responses;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase;
import com.apargo.services.template.common.constant.ApiHeaders;
import com.apargo.services.template.common.constant.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Analytics the template service owns (doc 98 task 2.5). Named {@code template-approvals} because
 * {@code /api/v1/analytics/templates} belongs to messaging (template sends). Same period frame as
 * every {@code /api/v1/analytics} report, plus {@code timezone} (doc 98 D2). The gateway requires
 * {@code project.templates.view}.
 */
@Slf4j
@Validated
@RestController
@RequestMapping(ApiPaths.ANALYTICS)
@RequiredArgsConstructor
@Tag(name = "Analytics", description = "Template approvals over a period")
public class TemplateAnalyticsController {

    private final TemplateApprovalAnalyticsUseCase approvals;

    @GetMapping("/template-approvals")
    @Operation(summary = "Template approvals: submitted, approved, rejected and why",
            description = "submitted counts templates sent to Meta for review (new ones, and edits sent back "
                    + "for review); approved, rejected, paused and disabled count Meta's decisions; failed "
                    + "counts requests Meta refused outright (not a review rejection, not in approvalRate). "
                    + "approvalRate = approved ÷ (approved + rejected) × 100. rejectionReasons are Meta's "
                    + "reasons, most frequent first. qualityChanges and categoryChanges list each change with "
                    + "the template's name. Each event counts on the day it was recorded. History is recorded "
                    + "from countingSince: earlier days are null (no data), and totals or comparison are null "
                    + "when their stretch starts before it.\n\nPeriod: period=TODAY, 7D, 30D or 90D (default "
                    + "30D), or from and to (yyyy-MM-dd, both inclusive, at most 92 days; they win over "
                    + "period). timezone: the IANA zone the days are counted in (the project's, from messaging "
                    + "settings); UTC when not sent; returned as timezone.")
    @ApiResponse(responseCode = "200", description = "Template approvals report")
    @ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: bad period, dates or timezone")
    public ResponseEntity<ApiEnvelope<TemplateApprovalsResponse>> templateApprovals(
            @Parameter(description = "Organization identifier", required = true)
            @RequestHeader(ApiHeaders.ORG_ID) @NotNull @Positive Long organizationId,
            @Parameter(description = "Project identifier", required = true)
            @RequestHeader(ApiHeaders.PROJECT_ID) @NotNull @Positive Long projectId,
            @Parameter(description = "TODAY, 7D, 30D or 90D", example = "30D")
            @RequestParam(required = false) String period,
            @Parameter(description = "Custom first day", example = "2026-12-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "Custom last day", example = "2026-12-16")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "IANA time zone for the days", example = "Asia/Kolkata")
            @RequestParam(required = false) String timezone) {

        log.info("Template approvals report organizationId={} projectId={} period={} from={} to={}",
                organizationId, projectId, period, from, to);
        return Responses.ok("Template approvals report fetched", TemplateApprovalsResponse.of(
                approvals.approvals(projectId, period, from, to, timezone)));
    }
}
