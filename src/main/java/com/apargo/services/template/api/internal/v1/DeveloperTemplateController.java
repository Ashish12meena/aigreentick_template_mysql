package com.apargo.services.template.api.internal.v1;

import com.apargo.services.template.api.mapper.TemplateDetailResponseMapper;
import com.apargo.services.template.api.mapper.TemplateResponseMapper;
import com.apargo.services.template.api.response.TemplateDetailResponseDto;
import com.apargo.services.template.api.response.TemplateResponseDto;
import com.apargo.services.template.api.response.common.ApiEnvelope;
import com.apargo.services.template.api.response.common.PageResponse;
import com.apargo.services.template.api.response.common.Responses;
import com.apargo.services.template.api.validation.OneOf;
import com.apargo.services.template.application.dto.result.TemplateDetailResult;
import com.apargo.services.template.application.dto.query.TemplateListQuery;
import com.apargo.services.template.application.dto.result.TemplateSummaryResult;
import com.apargo.services.template.application.port.in.GetTemplateUseCase;
import com.apargo.services.template.common.constant.ApiHeaders;
import com.apargo.services.template.common.constant.ApiPaths;
import com.apargo.services.template.common.constant.SecuritySchemes;
import com.apargo.services.template.common.constant.TemplateConstants;
import com.apargo.services.template.common.constant.TemplateConstants.SortFields;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Templates for the public developer API (Node developer-service, doc 114 D10).
 *
 * <p>The panel's list and the internal by-id read, for one caller: {@code InternalApiAuthFilter}
 * lets only developer-service's own key into {@link ApiPaths#INTERNAL_DEVELOPER}. Same parameters,
 * same rows and the same detail, through the same use case and mappers, so the developer API cannot
 * drift from what the panel shows. Scoped to {@code X-Project-Id}; a template of another project is
 * {@code TEMPLATE_NOT_FOUND}. To send only approved templates, developer-service passes
 * {@code status=APPROVED}.
 */
@Slf4j
@Validated
@RestController
@RequestMapping(ApiPaths.DEVELOPER_TEMPLATES)
@RequiredArgsConstructor
@SecurityRequirement(name = SecuritySchemes.INTERNAL_API_KEY)
@Tag(name = "Developer API Templates", description = "Template reads for Node developer-service")
public class DeveloperTemplateController {

    private final GetTemplateUseCase getTemplateUseCase;
    private final TemplateResponseMapper templateResponseMapper;
    private final TemplateDetailResponseMapper templateDetailResponseMapper;

    @GetMapping
    @Operation(summary = "List the project's templates (developer API)",
            description = "Same parameters and rows as GET /api/v1/templates/my-templates. Requires "
                    + "developer-service's X-Internal-Api-Key, X-Org-Id and X-Project-Id.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Page of templates (data = {items, pagination})"),
            @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED: not developer-service's key"),
            @ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: invalid page, size, sort, order or filter")
    })
    public ResponseEntity<ApiEnvelope<PageResponse<TemplateResponseDto>>> list(
            @Parameter(description = "Organization identifier", example = "55", required = true)
            @RequestHeader(ApiHeaders.ORG_ID) @NotNull @Positive Long organizationId,

            @Parameter(description = "Project identifier", example = "101", required = true)
            @RequestHeader(ApiHeaders.PROJECT_ID) @NotNull @Positive Long projectId,

            @Parameter(description = "Filter by status", example = "APPROVED")
            @RequestParam(required = false) TemplateStatus status,

            @Parameter(description = "Filter by category", example = "UTILITY")
            @RequestParam(required = false) TemplateCategory category,

            @Parameter(description = "Free-text search on template name", example = "order_update")
            @RequestParam(required = false) String search,

            @Parameter(description = "Only templates this business number can send: those of its WhatsApp "
                    + "Business Account (platform number id). 404 PHONE_NUMBER_NOT_IN_PROJECT for a number the "
                    + "project may not use", example = "12")
            @RequestParam(required = false) @Positive Long wabaPhoneNumberId,

            @Parameter(description = "false: only templates that can be sent as they are (no variable, header "
                    + "file or location, or carousel), e.g. for an acknowledgement picker; true: only those "
                    + "that need something filled in", example = "false")
            @RequestParam(required = false) Boolean needsInput,

            @Parameter(description = "Page number, starting at 0", example = "0")
            @RequestParam(defaultValue = TemplateConstants.Defaults.PAGE) @Min(0) int page,

            @Parameter(description = "Items per page, 1 to 100", example = "20")
            @RequestParam(defaultValue = TemplateConstants.Defaults.SIZE)
            @Min(1) @Max(TemplateConstants.Defaults.MAX_SIZE) int size,

            @Parameter(description = "Field to sort by", example = "updatedAt")
            @RequestParam(defaultValue = TemplateConstants.Defaults.SORT)
            @OneOf({SortFields.CREATED_AT, SortFields.UPDATED_AT, SortFields.NAME,
                    SortFields.STATUS, SortFields.CATEGORY, SortFields.LANGUAGE}) String sort,

            @Parameter(description = "Sort direction: asc or desc", example = "desc")
            @RequestParam(defaultValue = TemplateConstants.Defaults.ORDER)
            @OneOf(value = {"asc", "desc"}, ignoreCase = true) String order) {

        log.info("Developer API template list organizationId={} projectId={} status={} category={} page={} size={}",
                organizationId, projectId, status, category, page, size);

        Page<TemplateSummaryResult> results = getTemplateUseCase.list(new TemplateListQuery(organizationId,
                projectId, status, category, search, wabaPhoneNumberId, needsInput, page, size, sort, order));
        return Responses.ok(TemplateConstants.Messages.TEMPLATES_FETCHED,
                templateResponseMapper.toPageResponse(results));
    }

    @GetMapping(ApiPaths.TEMPLATE_BY_ID)
    @Operation(summary = "Get one template (developer API)",
            description = "Full detail (components, buttons, variables) as GET /internal/v1/templates/{templateId}.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Found"),
            @ApiResponse(responseCode = "401", description = "UNAUTHENTICATED: not developer-service's key"),
            @ApiResponse(responseCode = "404", description = "TEMPLATE_NOT_FOUND")
    })
    public ResponseEntity<ApiEnvelope<TemplateDetailResponseDto>> getById(
            @Parameter(description = "Template identifier", example = "1024", required = true)
            @PathVariable @NotNull @Positive Long templateId,

            @Parameter(description = "Organization identifier", example = "55", required = true)
            @RequestHeader(ApiHeaders.ORG_ID) @NotNull @Positive Long organizationId,

            @Parameter(description = "Project identifier", example = "101", required = true)
            @RequestHeader(ApiHeaders.PROJECT_ID) @NotNull @Positive Long projectId) {

        log.info("Developer API template read templateId={} organizationId={} projectId={}",
                templateId, organizationId, projectId);

        TemplateDetailResult template = getTemplateUseCase.getById(templateId, projectId);
        return Responses.ok(TemplateConstants.Messages.TEMPLATE_FETCHED,
                templateDetailResponseMapper.mapToDetailResponse(template));
    }
}
