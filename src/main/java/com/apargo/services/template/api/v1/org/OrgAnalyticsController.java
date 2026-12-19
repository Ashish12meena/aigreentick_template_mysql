package com.apargo.services.template.api.v1.org;

import com.apargo.services.template.api.response.analytics.AdminTemplateApprovalsResponse;
import com.apargo.services.template.api.response.common.ApiEnvelope;
import com.apargo.services.template.api.response.common.Responses;
import com.apargo.services.template.api.validation.OneOf;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.Ranking;
import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.common.constant.ApiHeaders;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Template approvals for organization users (doc 109 §6.3): the system report over the
 * organizations the gateway sent ({@link ReportOrganizations}). Which organizations those are and who
 * may call this is decided at the gateway (doc 109 D7).
 */
@Slf4j
@Validated
@RestController
@RequestMapping(ApiPaths.ORG_ANALYTICS)
@RequiredArgsConstructor
@Tag(name = "Organization analytics",
        description = "Template approvals of an organization and its children")
public class OrgAnalyticsController {

    private final AdminTemplateAnalyticsUseCase approvals;

    @GetMapping("/template-approvals")
    @Operation(summary = "Template approvals of the organization and its children",
            description = "As the admin template approvals report, over the organizations in X-Org-Ids, or X-Org-Id "
                    + "without it. organizationId and projectId narrow them; one outside them gives no activity. "
                    + "groupBy=organization (default) returns byOrganization, groupBy=project returns byProject.")
    @ApiResponse(responseCode = "200", description = "Template approvals report")
    @ApiResponse(responseCode = "400", description = "BAD_REQUEST: no organization header, or a malformed one")
    @ApiResponse(responseCode = "422",
            description = "VALIDATION_FAILED: bad period, dates, timezone, groupBy, sort or paging")
    public ResponseEntity<ApiEnvelope<AdminTemplateApprovalsResponse>> templateApprovals(
            @Parameter(description = "The acting organization", example = "5")
            @RequestHeader(name = ApiHeaders.ORG_ID, required = false) @Positive Long orgId,
            @Parameter(description = "The organizations to report on, comma-separated. Set by the gateway; "
                    + "without it, X-Org-Id only", example = "5,9")
            @RequestHeader(name = ApiHeaders.ORG_IDS, required = false) String orgIds,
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
            @Parameter(description = "organization or project", example = "organization")
            @RequestParam(defaultValue = "organization")
            @OneOf(value = {"organization", "project"}, ignoreCase = true) String groupBy,
            @Parameter(description = "Orders the ranking: submitted, approved or rejected", example = "submitted")
            @RequestParam(defaultValue = AdminTemplateAnalyticsUseCase.SORT_SUBMITTED)
            @OneOf({"submitted", "approved", "rejected"}) String sort,
            @Parameter(description = "asc or desc", example = "desc")
            @RequestParam(defaultValue = TemplateConstants.Defaults.ORDER)
            @OneOf(value = {"asc", "desc"}, ignoreCase = true) String order,
            @Parameter(description = "Page of the ranking, from 0", example = "0")
            @RequestParam(defaultValue = TemplateConstants.Defaults.PAGE) @Min(0) int page,
            @Parameter(description = "Page size of the ranking, 1 to 100", example = "20")
            @RequestParam(defaultValue = TemplateConstants.Defaults.SIZE)
            @Min(1) @Max(TemplateConstants.Defaults.MAX_SIZE) int size) {

        log.info("GET /api/v1/org/analytics/template-approvals orgId={} orgIds={} period={} from={} to={} "
                + "organizationId={} projectId={} groupBy={} sort={}", orgId, orgIds, period, from, to,
                organizationId, projectId, groupBy, sort);
        return Responses.ok("Template approvals report fetched", AdminTemplateApprovalsResponse.of(
                approvals.approvals(period, from, to, timezone,
                        ReportScope.within(ReportOrganizations.from(orgId, orgIds), organizationId, projectId),
                        "project".equalsIgnoreCase(groupBy) ? Ranking.PROJECT : Ranking.ORGANIZATION, sort,
                        !"asc".equalsIgnoreCase(order), page, size)));
    }
}
