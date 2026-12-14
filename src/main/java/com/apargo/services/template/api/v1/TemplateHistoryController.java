package com.apargo.services.template.api.v1;

import com.apargo.services.template.api.response.common.ApiEnvelope;
import com.apargo.services.template.api.response.common.Responses;
import com.apargo.services.template.api.response.history.TemplateHistoryResponse;
import com.apargo.services.template.application.port.in.TemplateHistoryUseCase;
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
 * One template's change history (doc 98 task 3.3): status, quality rating and category changes,
 * newest first, with a cursor. The gateway's {@code templates} route covers the path and requires
 * {@code project.templates.view}.
 */
@Slf4j
@Validated
@RestController
@RequestMapping(ApiPaths.TEMPLATES)
@RequiredArgsConstructor
@Tag(name = "Templates")
public class TemplateHistoryController {

    private final TemplateHistoryUseCase history;

    @GetMapping(ApiPaths.TEMPLATE_HISTORY)
    @Operation(summary = "A template's status, quality and category changes",
            description = "Newest first, a page at a time. Follow pagination.nextCursor (absent on the last "
                    + "page); rows recorded while paging never shift a page. field narrows to STATUS, QUALITY "
                    + "or CATEGORY. from and to (yyyy-MM-dd, both inclusive, at most 92 days) are days in "
                    + "timezone (IANA, default UTC); without them the whole history is listed. Changes are "
                    + "recorded from 13 Dec 2026 on (doc 98 task 1.2); earlier ones are not in the list.")
    @ApiResponse(responseCode = "200", description = "Page of changes (data = {items, pagination})")
    @ApiResponse(responseCode = "404", description = "TEMPLATE_NOT_FOUND: not a template of this project")
    @ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: bad field, dates, timezone, size or cursor")
    public ResponseEntity<ApiEnvelope<TemplateHistoryResponse>> history(
            @Parameter(description = "Template identifier", example = "1024", required = true)
            @PathVariable @NotNull @Positive Long templateId,
            @Parameter(description = "Organization identifier", required = true)
            @RequestHeader(ApiHeaders.ORG_ID) @NotNull @Positive Long organizationId,
            @Parameter(description = "Project identifier", required = true)
            @RequestHeader(ApiHeaders.PROJECT_ID) @NotNull @Positive Long projectId,
            @Parameter(description = "STATUS, QUALITY or CATEGORY; all when absent", example = "STATUS")
            @RequestParam(required = false) String field,
            @Parameter(description = "First day", example = "2026-12-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "Last day, inclusive", example = "2026-12-16")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "IANA time zone for from and to", example = "Asia/Kolkata")
            @RequestParam(required = false) String timezone,
            @Parameter(description = "nextCursor of the page before; absent for the first page")
            @RequestParam(required = false) String cursor,
            @Parameter(description = "Items per page, 1 to 100", example = "50")
            @RequestParam(defaultValue = "" + TemplateHistoryUseCase.DEFAULT_SIZE) int size) {

        log.info("Template history templateId={} organizationId={} projectId={} field={} from={} to={}",
                templateId, organizationId, projectId, field, from, to);
        return Responses.ok("Template history fetched", TemplateHistoryResponse.of(
                history.history(templateId, projectId, field, from, to, timezone, cursor, size)));
    }
}
