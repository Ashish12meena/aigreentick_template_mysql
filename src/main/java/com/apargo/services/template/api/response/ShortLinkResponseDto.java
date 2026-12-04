package com.apargo.services.template.api.response;

import java.util.List;

import com.apargo.services.template.application.dto.result.ShortLinkResult;

/**
 * A click-tracking short link on a template button (doc 84 §4.1).
 *
 * @param cardIndex   -1 for a top-level button, else the carousel card's position
 * @param buttonIndex the button's index
 * @param shortLinkId the short-link service's link id (UUID)
 * @param shortCode   the {@code <code>} in {@code /s/<code>/{{1}}}
 */
public record ShortLinkResponseDto(int cardIndex, int buttonIndex, String shortLinkId, String shortCode) {

    public static ShortLinkResponseDto of(ShortLinkResult r) {
        return new ShortLinkResponseDto(r.cardIndex(), r.buttonIndex(), r.shortLinkId(), r.shortCode());
    }

    /** Null in, null out, so a response that did not load the links leaves the field out. */
    public static List<ShortLinkResponseDto> listOf(List<ShortLinkResult> results) {
        return results == null ? null : results.stream().map(ShortLinkResponseDto::of).toList();
    }
}
