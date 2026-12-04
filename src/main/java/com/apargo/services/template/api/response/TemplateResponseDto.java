package com.apargo.services.template.api.response;

import java.util.List;
import java.time.Instant;

import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;


@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class TemplateResponseDto {
    private Long id;
    private String name;
    private TemplateStatus status;
    private TemplateCategory category;
    private String language;
    private String metaTemplateId;
    private Instant createdAt;
    private Instant updatedAt;
    private String errorMessage;
    private JsonNode errorPayload;

    /** Doc 84: true when a URL button carries a click-tracking short link. */
    private Boolean clickTracking;
    /** Doc 84: the template's click-tracking short links. */
    private List<ShortLinkResponseDto> shortLinks;
    /** Doc 84: short links the builder may now delete (draft update, delete). Absent when none. */
    private List<String> releasedShortLinkIds;

    public TemplateResponseDto(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public TemplateResponseDto(String errorMessage, JsonNode errorPayload) {
        this.errorMessage = errorMessage;
        this.errorPayload = errorPayload;
    }
}