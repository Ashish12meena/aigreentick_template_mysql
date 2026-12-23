package com.apargo.services.template.infrastructure.client.account;

import lombok.Getter;
import lombok.Setter;

/**
 * The fields of waba-service's {@code WabaAccountRefResponse} this service reads. Unknown fields
 * are ignored.
 */
@Getter
@Setter
public class WabaAccountRefResponse {
    private Long id;
    private Long organizationId;
    /** Meta's WABA id, the one stored on every template ({@code whatsapp_templates.waba_id}). */
    private String wabaId;
}
