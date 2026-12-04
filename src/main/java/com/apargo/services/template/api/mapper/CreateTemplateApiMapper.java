package com.apargo.services.template.api.mapper;

import com.apargo.services.template.api.response.ShortLinkResponseDto;
import org.springframework.stereotype.Component;

import com.apargo.services.template.api.request.CreateTemplateRequestDto;
import com.apargo.services.template.api.response.TemplateResponseDto;
import com.apargo.services.template.application.dto.command.CreateTemplateCommand;
import com.apargo.services.template.application.dto.command.EditTemplateCommand;
import com.apargo.services.template.application.dto.command.UpdateDraftTemplateCommand;
import com.apargo.services.template.application.dto.result.TemplateResult;

/**
 * The ONLY place that converts between the REST contract
 * ({@code api.dto.request.create.CreateTemplateRequestDto} /
 * {@code api.dto.response.TemplateResponseDto}) and the application
 * layer's own boundary types
 * ({@code application.dto.command.CreateTemplateCommand} /
 * {@code application.dto.result.TemplateResult}).
 *
 * This mapper is allowed to depend on both {@code api.dto} and
 * {@code application.dto} — that dependency direction (api → application)
 * is the one direction docs/rules.md allows. The use case itself never sees
 * {@code CreateTemplateRequestDto} or {@code TemplateResponseDto}.
 */
@Component
public class CreateTemplateApiMapper {

    public CreateTemplateCommand toCommand(CreateTemplateRequestDto request, Long projectId, Long organizationId, String wabaId) {
        return CreateTemplateCommand.builder()
                .templateData(request.getTemplate())
                .variables(request.getVariables())
                .shortLinks(request.getShortLinks())
                .wabaId(wabaId)
                .projectId(projectId)
                .organizationId(organizationId)
                .draft(request.isDraft())
                .build();
    }

    public UpdateDraftTemplateCommand toUpdateCommand(
            CreateTemplateRequestDto request, Long templateId, Long projectId, Long organizationId,String wabaId) {
        return UpdateDraftTemplateCommand.builder()
                .templateId(templateId)
                .projectId(projectId)
                .organizationId(organizationId)
                .templateData(request.getTemplate())
                .variables(request.getVariables())
                .shortLinks(request.getShortLinks())
                .wabaId(wabaId)
                .build();
    }

    public EditTemplateCommand toEditCommand(
            CreateTemplateRequestDto request, Long templateId, Long projectId, Long organizationId) {
        return EditTemplateCommand.builder()
                .templateId(templateId)
                .projectId(projectId)
                .organizationId(organizationId)
                .templateData(request.getTemplate())
                .variables(request.getVariables())
                .shortLinks(request.getShortLinks())
                .build();
    }

    public TemplateResponseDto toResponseDto(TemplateResult result) {
        return TemplateResponseDto.builder()
                .id(result.getId())
                .name(result.getName())
                .status(result.getStatus())
                .category(result.getCategory())
                .language(result.getLanguage())
                .metaTemplateId(result.getMetaTemplateId())
                .createdAt(result.getCreatedAt())
                .updatedAt(result.getUpdatedAt())
                .errorMessage(result.getErrorMessage())
                .errorPayload(result.getErrorPayload())
                .clickTracking(result.getClickTracking())
                .shortLinks(ShortLinkResponseDto.listOf(result.getShortLinks()))
                .releasedShortLinkIds(result.getReleasedShortLinkIds())
                .build();
    }
}
