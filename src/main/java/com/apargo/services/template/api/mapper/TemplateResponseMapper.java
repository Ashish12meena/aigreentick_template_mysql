package com.apargo.services.template.api.mapper;

import com.apargo.services.template.api.response.ShortLinkResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import com.apargo.services.template.api.response.TemplateResponseDto;
import com.apargo.services.template.api.response.common.PageResponse;
import com.apargo.services.template.application.dto.result.TemplateSummaryResult;

/**
 * Maps list-level use-case results to the REST response shape.
 */
@Component
public class TemplateResponseMapper {

    /** Converts a use-case result (application layer) into the REST response shape. */
    public TemplateResponseDto toResponseDto(TemplateSummaryResult r) {
        return TemplateResponseDto.builder()
                .id(r.getId())
                .name(r.getName())
                .status(r.getStatus())
                .category(r.getCategory())
                .language(r.getLanguage())
                .metaTemplateId(r.getMetaTemplateId())
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .clickTracking(r.getClickTracking())
                .shortLinks(ShortLinkResponseDto.listOf(r.getShortLinks()))
                .hasVariables(r.getHasVariables())
                .needsInput(r.getNeedsInput())
                .build();
    }

    /** Converts a page of use-case results into the standard {@code {items, pagination}} list payload. */
    public PageResponse<TemplateResponseDto> toPageResponse(Page<TemplateSummaryResult> page) {
        return PageResponse.from(page, this::toResponseDto);
    }
}
