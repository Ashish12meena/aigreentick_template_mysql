package com.apargo.services.template.api.v1;

import com.apargo.services.template.api.response.analytics.TemplateMetaAnalyticsResponse;
import com.apargo.services.template.api.response.common.ApiEnvelope;
import com.apargo.services.template.api.response.common.Responses;
import com.apargo.services.template.application.dto.TenantScope;
import com.apargo.services.template.application.port.in.TemplateMetaAnalyticsUseCase;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Meta's own figures for one template (doc 98 task 5.2). The gateway's {@code templates} route covers
 * the path and requires {@code project.templates.view}.
 */
@Slf4j
@Validated
@RestController
@RequestMapping(ApiPaths.TEMPLATES)
@RequiredArgsConstructor
@Tag(name = "Templates")
public class TemplateMetaAnalyticsController {

    private final TemplateMetaAnalyticsUseCase metaAnalytics;

    @GetMapping(ApiPaths.TEMPLATE_META_ANALYTICS)
    @Operation(summary = "Meta's clicks per button and cost for a template",
            description = "Read from Meta's template_analytics and kept for an hour (asOf = when Meta was asked). "
                    + "Needs the WABA's template insights, switched on once with POST "
                    + "/api/v1/waba-accounts/{id}/template-insights; until then availability is NOT_ENABLED and "
                    + "there are no figures. A field Meta reported nothing for is absent, never 0. Cost is "
                    + "absent for a WABA on a partner's credit line. Meta counts clicks only on URL and "
                    + "quick-reply buttons of MARKETING and UTILITY templates, and reads and clicks only for 7 "
                    + "days after a message is sent.\n\nPeriod: period=TODAY, 7D, 30D (default) or 90D, or from "
                    + "and to (yyyy-MM-dd, both inclusive), within the last 90 days. timezone (IANA, default "
                    + "UTC) decides which day is today; the days themselves are the WABA's at Meta, returned as "
                    + "timezone.")
    @ApiResponse(responseCode = "200", description = "Meta's figures, or why there are none (availability)")
    @ApiResponse(responseCode = "404", description = "TEMPLATE_NOT_FOUND: not a template of this project")
    @ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: bad period, dates or timezone, or older "
            + "than 90 days")
    @ApiResponse(responseCode = "502", description = "DEPENDENCY_FAILURE: Meta refused or failed; "
            + "WABA_CREDENTIALS_UNAVAILABLE: no usable Meta token")
    @ApiResponse(responseCode = "504", description = "TIMEOUT: Meta did not answer in time")
    public ResponseEntity<ApiEnvelope<TemplateMetaAnalyticsResponse>> metaAnalytics(
            @Parameter(description = "Template identifier", example = "1024", required = true)
            @PathVariable @NotNull @Positive Long templateId,
            @Parameter(description = "Organization identifier", required = true)
            @RequestHeader(ApiHeaders.ORG_ID) @NotNull @Positive Long organizationId,
            @Parameter(description = "Project identifier", required = true)
            @RequestHeader(ApiHeaders.PROJECT_ID) @NotNull @Positive Long projectId,
            @Parameter(description = "TODAY, 7D, 30D or 90D", example = "30D")
            @RequestParam(required = false) String period,
            @Parameter(description = "Custom first day", example = "2026-12-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "Custom last day", example = "2026-12-15")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "IANA time zone that decides today", example = "Asia/Kolkata")
            @RequestParam(required = false) String timezone) {

        log.info("Template Meta analytics templateId={} organizationId={} projectId={} period={} from={} to={}",
                templateId, organizationId, projectId, period, from, to);
        return Responses.ok("Template Meta analytics fetched", TemplateMetaAnalyticsResponse.of(
                metaAnalytics.metaAnalytics(templateId, new TenantScope(organizationId, projectId), period, from, to,
                        timezone)));
    }
}
