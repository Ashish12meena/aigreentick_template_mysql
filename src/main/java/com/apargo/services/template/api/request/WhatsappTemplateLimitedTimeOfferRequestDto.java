package com.apargo.services.template.api.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * The {@code limited_time_offer} block of a LIMITED_TIME_OFFER component.
 *
 * <p>Meta requires it: the component's own {@code text} is not read, and a
 * component without this block is refused with "component of type
 * LIMITED_TIME_OFFER is missing expected field(s) (limited_time_offer)".
 * {@code MetaTemplateJson} writes it as {@code limited_time_offer} /
 * {@code has_expiration}.
 */
@Data
public class WhatsappTemplateLimitedTimeOfferRequestDto {

    @NotBlank(message = "limitedTimeOffer.text is required")
    @Size(max = 16, message = "limitedTimeOffer.text must not exceed 16 characters")
    private String text;

    /** True shows the offer's expiry in the delivered message; needs a COPY_CODE button. */
    private Boolean hasExpiration;
}
