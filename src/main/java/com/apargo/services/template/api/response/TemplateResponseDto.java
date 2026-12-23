package com.apargo.services.template.api.response;

import java.util.List;
import java.time.Instant;

import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;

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

    /** List rows only: the template has at least one {{n}} variable. */
    @Schema(description = "The template has at least one {{n}} variable. "
            + "List rows only.", example = "false")
    private Boolean hasVariables;
    /** List rows only: a send must fill something in (variable, header file or location, carousel). */
    @Schema(description = "A send must fill something in: a variable, a "
            + "header file or location, or carousel cards. False means it can be sent as it is, e.g. as an "
            + "opt-in / opt-out acknowledgement. List rows only.", example = "false")
    private Boolean needsInput;

    public TemplateResponseDto(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public TemplateResponseDto(String errorMessage, JsonNode errorPayload) {
        this.errorMessage = errorMessage;
        this.errorPayload = errorPayload;
    }
}