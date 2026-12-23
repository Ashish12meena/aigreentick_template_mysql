package com.apargo.services.template.application.port.out;

import com.apargo.services.template.application.dto.TenantScope;

/**
 * Which WhatsApp Business Account a business number belongs to, from waba-service. Used to list
 * only the templates a number can send: WhatsApp sends a template only from the WABA that owns it.
 */
public interface WabaNumberDirectoryPort {

    /**
     * Meta's WABA id of the number, the value stored on templates.
     *
     * @param wabaPhoneNumberId the platform id of the number, as messaging and waba use it
     * @throws com.apargo.services.template.common.exception.ResourceNotFoundException
     *         PHONE_NUMBER_NOT_IN_PROJECT when the number is unknown, another organisation's, or not
     *         usable from the project
     * @throws com.apargo.services.template.common.exception.ExternalServiceException when
     *         waba-service could not answer
     */
    String wabaIdOfNumber(long wabaPhoneNumberId, TenantScope tenant);
}
