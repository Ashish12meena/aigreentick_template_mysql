package com.apargo.services.template.application.port.in;

import com.apargo.services.template.application.dto.query.TemplateListQuery;
import org.springframework.data.domain.Page;

import com.apargo.services.template.application.dto.result.TemplateDetailResult;
import com.apargo.services.template.application.dto.result.TemplateSummaryResult;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;

/**
 * Driving port: read-only access to templates — single lookups and a
 * filtered, paginated listing.
 *
 * <p>Single-template lookups return {@link TemplateDetailResult}, not the
 * {@code WhatsappTemplate} entity: the implementation walks the full
 * component/button/carousel graph while its transaction is open and hands
 * back a flat, detached result, so callers (controllers) never touch a
 * lazy-loaded entity outside a session.
 *
 * Implemented by {@link com.apargo.services.template.application.usecase.GetTemplateUseCaseImpl}.
 */
public interface GetTemplateUseCase {

    TemplateDetailResult getById(Long templateId, Long projectId);

    TemplateDetailResult getByNameAndLanguage(Long projectId, String name, String language, String wabaId);

    /**
     * @throws com.apargo.services.template.common.exception.ResourceNotFoundException
     *         PHONE_NUMBER_NOT_IN_PROJECT for a {@code wabaPhoneNumberId} the project may not use
     * @throws com.apargo.services.template.common.exception.ExternalServiceException when
     *         waba-service could not resolve the number
     */
    Page<TemplateSummaryResult> list(TemplateListQuery query);
}
