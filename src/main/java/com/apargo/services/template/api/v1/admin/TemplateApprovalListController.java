package com.apargo.services.template.api.v1.admin;

import com.apargo.services.template.api.request.TemplateApprovalParams;
import com.apargo.services.template.api.request.TemplateRejectionParams;
import com.apargo.services.template.api.response.common.ApiEnvelope;
import com.apargo.services.template.api.response.common.PageResponse;
import com.apargo.services.template.api.response.common.Pagination;
import com.apargo.services.template.api.response.common.Responses;
import com.apargo.services.template.api.v1.org.ReportOrganizations;
import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.RejectedTemplate;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.RejectionPage;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.ReportFile;
import com.apargo.services.template.common.constant.ApiHeaders;
import com.apargo.services.template.common.constant.ApiPaths;
import com.apargo.services.template.common.constant.TemplateConstants;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * The rejected templates behind the approvals report, and the report's files (issue 141).
 *
 * <p>{@code /system/**} covers every organization; {@code /org/**} only those the gateway sent
 * ({@link ReportOrganizations}). Who may call them is decided at the gateway.
 */
@Validated
@RestController
@RequiredArgsConstructor
@Tag(name = "Template approvals report: lists", description = "Rejected templates, and the report as a file")
public class TemplateApprovalListController {

    private static final String REJECTIONS = "/template-approvals/rejections";
    private static final String REJECTIONS_FILE = REJECTIONS + "/export";
    private static final String APPROVALS_FILE = "/template-approvals/export";
    private static final String REJECTIONS_HELP = "One row per rejection in the period, so reason with a value of the "
            + "report's topRejectionReasons lists as many rows as its count. The template's name, category and "
            + "language are as they are now.";
    private static final String APPROVALS_HELP = "The report's list with the same filters and order, every row: one "
            + "per organization, or per project with groupBy=project.";
    private static final String FORMAT_HELP = "CSV (default, UTF-8 with BOM) or XLSX";
    private static final String ORGANIZATIONS_HELP = "The organizations to report on, comma-separated. Set by the "
            + "gateway; without it, X-Org-Id only";
    private static final String BAD_HEADER = "BAD_REQUEST: no organization header, or a malformed one";
    private static final String BAD_VALUE = "VALIDATION_FAILED: a bad filter, date, sort, page or format";

    private final TemplateApprovalListUseCase lists;

    // ── every organization ──────────────────────────────────────────────────

    @GetMapping(ApiPaths.ADMIN_ANALYTICS + REJECTIONS)
    @Operation(summary = "List rejected templates of every organization", description = REJECTIONS_HELP)
    @ApiResponse(responseCode = "200", description = "One page of rejections")
    @ApiResponse(responseCode = "422", description = BAD_VALUE)
    public ResponseEntity<ApiEnvelope<PageResponse<RejectedTemplate>>> systemRejections(
            @Valid @ParameterObject TemplateRejectionParams params,
            @RequestParam(defaultValue = TemplateConstants.Defaults.PAGE) @Min(0) int page,
            @RequestParam(defaultValue = TemplateConstants.Defaults.SIZE)
            @Min(1) @Max(TemplateConstants.Defaults.MAX_SIZE) int size) {
        return list(params, ReportScope.system(params.organizationId(), params.projectId()), page, size);
    }

    @GetMapping(ApiPaths.ADMIN_ANALYTICS + REJECTIONS_FILE)
    @Operation(summary = "Download rejected templates of every organization", description = REJECTIONS_HELP)
    @ApiResponse(responseCode = "200", description = "The file")
    @ApiResponse(responseCode = "422", description = BAD_VALUE)
    public void systemRejectionsFile(@Valid @ParameterObject TemplateRejectionParams params,
                                     @Parameter(description = FORMAT_HELP)
                                     @RequestParam(required = false) String format,
                                     HttpServletResponse response) throws IOException {
        ReportScope scope = ReportScope.system(params.organizationId(), params.projectId());
        send(lists.exportRejections(params.toQuery(scope), format), response);
    }

    @GetMapping(ApiPaths.ADMIN_ANALYTICS + APPROVALS_FILE)
    @Operation(summary = "Download the template approvals report of every organization", description = APPROVALS_HELP)
    @ApiResponse(responseCode = "200", description = "The file")
    @ApiResponse(responseCode = "422", description = BAD_VALUE)
    public void systemApprovalsFile(@Valid @ParameterObject TemplateApprovalParams params,
                                    @Parameter(description = FORMAT_HELP)
                                    @RequestParam(required = false) String format,
                                    HttpServletResponse response) throws IOException {
        send(params.file(lists, ReportScope.system(params.organizationId(), params.projectId()), format), response);
    }

    // ── an organization and its children ────────────────────────────────────

    @GetMapping(ApiPaths.ORG_ANALYTICS + REJECTIONS)
    @Operation(summary = "List rejected templates of the organization and its children",
            description = REJECTIONS_HELP)
    @ApiResponse(responseCode = "200", description = "One page of rejections")
    @ApiResponse(responseCode = "400", description = BAD_HEADER)
    @ApiResponse(responseCode = "422", description = BAD_VALUE)
    public ResponseEntity<ApiEnvelope<PageResponse<RejectedTemplate>>> organizationRejections(
            @Parameter(description = "The acting organization", example = "5")
            @RequestHeader(name = ApiHeaders.ORG_ID, required = false) @Positive Long orgId,
            @Parameter(description = ORGANIZATIONS_HELP, example = "5,9")
            @RequestHeader(name = ApiHeaders.ORG_IDS, required = false) String orgIds,
            @Valid @ParameterObject TemplateRejectionParams params,
            @RequestParam(defaultValue = TemplateConstants.Defaults.PAGE) @Min(0) int page,
            @RequestParam(defaultValue = TemplateConstants.Defaults.SIZE)
            @Min(1) @Max(TemplateConstants.Defaults.MAX_SIZE) int size) {
        return list(params, ReportScope.within(ReportOrganizations.from(orgId, orgIds), params.organizationId(),
                params.projectId()), page, size);
    }

    @GetMapping(ApiPaths.ORG_ANALYTICS + REJECTIONS_FILE)
    @Operation(summary = "Download rejected templates of the organization and its children",
            description = REJECTIONS_HELP)
    @ApiResponse(responseCode = "200", description = "The file")
    @ApiResponse(responseCode = "400", description = BAD_HEADER)
    @ApiResponse(responseCode = "422", description = BAD_VALUE)
    public void organizationRejectionsFile(
            @Parameter(description = "The acting organization", example = "5")
            @RequestHeader(name = ApiHeaders.ORG_ID, required = false) @Positive Long orgId,
            @Parameter(description = ORGANIZATIONS_HELP, example = "5,9")
            @RequestHeader(name = ApiHeaders.ORG_IDS, required = false) String orgIds,
            @Valid @ParameterObject TemplateRejectionParams params,
            @Parameter(description = FORMAT_HELP) @RequestParam(required = false) String format,
            HttpServletResponse response) throws IOException {
        ReportScope scope = ReportScope.within(ReportOrganizations.from(orgId, orgIds), params.organizationId(),
                params.projectId());
        send(lists.exportRejections(params.toQuery(scope), format), response);
    }

    @GetMapping(ApiPaths.ORG_ANALYTICS + APPROVALS_FILE)
    @Operation(summary = "Download the template approvals report of the organization and its children",
            description = APPROVALS_HELP)
    @ApiResponse(responseCode = "200", description = "The file")
    @ApiResponse(responseCode = "400", description = BAD_HEADER)
    @ApiResponse(responseCode = "422", description = BAD_VALUE)
    public void organizationApprovalsFile(
            @Parameter(description = "The acting organization", example = "5")
            @RequestHeader(name = ApiHeaders.ORG_ID, required = false) @Positive Long orgId,
            @Parameter(description = ORGANIZATIONS_HELP, example = "5,9")
            @RequestHeader(name = ApiHeaders.ORG_IDS, required = false) String orgIds,
            @Valid @ParameterObject TemplateApprovalParams params,
            @Parameter(description = FORMAT_HELP) @RequestParam(required = false) String format,
            HttpServletResponse response) throws IOException {
        send(params.file(lists, ReportScope.within(ReportOrganizations.from(orgId, orgIds), params.organizationId(),
                params.projectId()), format), response);
    }

    private ResponseEntity<ApiEnvelope<PageResponse<RejectedTemplate>>> list(
            TemplateRejectionParams params, ReportScope scope, int page, int size) {
        RejectionPage found = lists.rejections(params.toQuery(scope), page, size);
        int totalPages = (int) ((found.totalItems() + size - 1) / size);
        return Responses.ok("Rejected templates fetched", new PageResponse<>(found.items(),
                new Pagination(page, size, found.totalItems(), totalPages, page + 1 < totalPages, page > 0)));
    }

    private static void send(ReportFile file, HttpServletResponse response) throws IOException {
        response.setContentType(file.contentType());
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(file.fileName()).build().toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        file.body().writeTo(response.getOutputStream());
        response.flushBuffer();
    }
}
