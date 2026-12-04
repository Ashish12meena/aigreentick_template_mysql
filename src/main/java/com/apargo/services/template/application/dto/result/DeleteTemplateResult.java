package com.apargo.services.template.application.dto.result;

import java.util.List;

/**
 * Outcome of deleting one template.
 *
 * @param deleted              rows soft-deleted (1 on success)
 * @param releasedShortLinkIds click-tracking short links (doc 84 §4.5) the caller may now delete in
 *                             the short-link service: the template's links when it was never sent
 *                             (DRAFT, FAILED, REJECTED), else empty. Never null
 */
public record DeleteTemplateResult(int deleted, List<String> releasedShortLinkIds) {
}
