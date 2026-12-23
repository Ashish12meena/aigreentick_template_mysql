package com.apargo.services.template.application.dto.result;

import java.util.List;
import java.time.Instant;

import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Lightweight per-row shape used by {@code GetTemplateUseCase.list(...)}.
 * Kept separate from {@link TemplateResult} because a list row never
 * carries error fields — it's a smaller, purpose-specific shape.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class TemplateSummaryResult {
    private Long id;
    private String name;
    private TemplateStatus status;
    private TemplateCategory category;
    private String language;
    private String metaTemplateId;
    private Instant createdAt;
    private Instant updatedAt;

    /** Doc 84: true when a URL button carries a click-tracking short link. Null when not loaded. */
    private Boolean clickTracking;
    /** Doc 84: the template's click-tracking short links. Null when not loaded. */
    private List<ShortLinkResult> shortLinks;

    /** The template has at least one {@code {{n}}} variable. */
    private Boolean hasVariables;
    /** A send must fill something in: a variable, a header file or location, or carousel cards. */
    private Boolean needsInput;
}
