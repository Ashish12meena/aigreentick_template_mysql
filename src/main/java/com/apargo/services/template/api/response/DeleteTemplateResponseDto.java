package com.apargo.services.template.api.response;

import java.util.List;

/**
 * Body of {@code DELETE /api/v1/templates/{id}} (doc 84 §4.5).
 *
 * @param releasedShortLinkIds short links the builder may now delete in the short-link service.
 *                             Empty when the template was ever sent: its links stay, so buttons in
 *                             delivered messages keep working
 */
public record DeleteTemplateResponseDto(List<String> releasedShortLinkIds) {
}
