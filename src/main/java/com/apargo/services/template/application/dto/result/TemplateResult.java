package com.apargo.services.template.application.dto.result;

import java.util.List;
import java.time.Instant;

import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Output of {@code CreateTemplateUseCase} / {@code UpdateDraftTemplateUseCase}
 * / {@code SubmitDraftToMetaUseCase} — this is the application layer's own
 * result shape. It is deliberately NOT the same class as
 * {@code api.dto.response.TemplateResponseDto}: the API layer maps this to
 * whatever shape the REST contract needs, so this class is free to evolve
 * with the use case rather than with the HTTP response body.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class TemplateResult {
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

    /** Doc 84: true when a URL button carries a click-tracking short link. Null when not loaded. */
    private Boolean clickTracking;
    /** Doc 84: the template's click-tracking short links. Null when not loaded. */
    private List<ShortLinkResult> shortLinks;
    /** Doc 84: short links the caller may now delete (draft update / delete). Null when none. */
    private List<String> releasedShortLinkIds;
}
