package com.apargo.services.template.application.dto.query;

import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;

/**
 * The filters, page and order of the template list ({@code GET /api/v1/templates/my-templates}
 * and the developer API's twin). Every filter is optional (null = no condition).
 *
 * @param wabaPhoneNumberId only templates this business number can send: those of its WhatsApp
 *                          Business Account (platform number id, as in messaging and waba)
 * @param needsInput        {@code false}: only templates that can be sent as they are, with no
 *                          variable, header file or location, or carousel; {@code true}: only
 *                          those that need something filled in
 */
public record TemplateListQuery(
        Long organizationId,
        Long projectId,
        TemplateStatus status,
        TemplateCategory category,
        String search,
        Long wabaPhoneNumberId,
        Boolean needsInput,
        int page,
        int size,
        String sortBy,
        String sortDir) {
}
