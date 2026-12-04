package com.apargo.services.template.application.dto.result;

import java.util.Comparator;
import java.util.List;

import com.apargo.services.template.domain.model.WhatsappTemplateShortLink;

/**
 * A click-tracking short link on a template button (doc 84), as the application layer returns it.
 *
 * @param cardIndex   -1 for a top-level button, else the carousel card's position
 * @param buttonIndex the button's index, as Meta addresses it at send time
 * @param shortLinkId the short-link service's link id (UUID)
 * @param originalUrl where the short link redirects; display only
 */
public record ShortLinkResult(int cardIndex, int buttonIndex, String shortLinkId, String originalUrl) {

    private static final Comparator<ShortLinkResult> ORDER =
            Comparator.comparingInt(ShortLinkResult::cardIndex).thenComparingInt(ShortLinkResult::buttonIndex);

    public static ShortLinkResult of(WhatsappTemplateShortLink row) {
        return new ShortLinkResult(
                row.getCardIndex() == null ? -1 : row.getCardIndex(),
                row.getButtonIndex(),
                row.getShortLinkId(),
                row.getOriginalUrl());
    }

    /** Rows as results, card then button order. Never null. */
    public static List<ShortLinkResult> listOf(List<WhatsappTemplateShortLink> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream().map(ShortLinkResult::of).sorted(ORDER).toList();
    }

    /** Whether the button at this position is tracked. */
    public static boolean tracks(List<ShortLinkResult> links, int card, Integer button) {
        if (links == null || button == null) {
            return false;
        }
        return links.stream().anyMatch(l -> l.cardIndex() == card && l.buttonIndex() == button);
    }
}
