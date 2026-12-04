package com.apargo.services.template.application.service;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.apargo.services.template.api.request.TemplateShortLinkRequestDto;
import com.apargo.services.template.common.error.ErrorCode;
import com.apargo.services.template.common.exception.DuplicateResourceException;
import com.apargo.services.template.common.exception.InvalidTemplateStateException;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateShortLink;
import com.apargo.services.template.domain.repository.WhatsappTemplateShortLinkRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Attaches click-tracking short links to a template's buttons (doc 84).
 *
 * <p>The rows live on {@link WhatsappTemplate#getShortLinks()} and are saved by cascade, in the
 * same transaction as the template itself. This class holds the rules around them:
 * <ul>
 *   <li>a link sits on one template only,</li>
 *   <li>only a DRAFT's links are ever replaced,</li>
 *   <li>a tracked template is never edited.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShortLinkAttachmentService {

    private final WhatsappTemplateShortLinkRepository repository;

    /**
     * Refuses a link already on another template (409). The unique key {@code uk_tsl_short_link}
     * is the real guarantee under concurrency; this gives the caller a named error first.
     *
     * @param ownTemplateId the template being updated, whose own rows do not count; null on create
     */
    public void ensureNotInUse(List<TemplateShortLinkRequestDto> links, Long ownTemplateId) {
        if (links == null || links.isEmpty()) {
            return;
        }
        List<String> ids = links.stream().filter(Objects::nonNull)
                .map(TemplateShortLinkRequestDto::getShortLinkId).filter(Objects::nonNull)
                .map(id -> id.toLowerCase(Locale.ROOT)).distinct().toList();
        if (ids.isEmpty()) {
            return;
        }
        List<WhatsappTemplateShortLink> taken = repository.findByShortLinkIdIn(ids).stream()
                .filter(row -> ownTemplateId == null || !ownTemplateId.equals(row.getTemplate().getId()))
                .toList();
        if (!taken.isEmpty()) {
            String which = taken.stream().map(WhatsappTemplateShortLink::getShortLinkId)
                    .collect(Collectors.joining(", "));
            throw new DuplicateResourceException(ErrorCode.CONFLICT,
                    "Short link already used by another template: " + which
                            + ". Create a new short link for this template");
        }
    }

    /** Adds a row per requested link to a template being created. Saved with the template. */
    public void attach(WhatsappTemplate template, List<TemplateShortLinkRequestDto> links) {
        if (links == null) {
            return;
        }
        for (TemplateShortLinkRequestDto link : links) {
            if (link != null) {
                template.addShortLink(row(template, link));
            }
        }
    }

    /**
     * Makes a DRAFT's links match the request and returns the ids it dropped, which the builder
     * may delete in the short-link service (a draft was never sent).
     *
     * <p>Rows that stay (same button, same link) are kept as they are. Removed rows are flushed
     * before new ones are added: Hibernate inserts before it deletes, so replacing the link on a
     * button in one flush would trip {@code uk_tsl_template_button}.
     *
     * @param flush flushes the persistence context; the caller's transaction must be open
     */
    public List<String> replaceOnDraft(WhatsappTemplate draft, List<TemplateShortLinkRequestDto> links,
                                       Runnable flush) {
        if (draft.getStatus() != TemplateStatus.DRAFT) {
            throw new InvalidTemplateStateException(
                    "Template id=" + draft.getId() + " is " + draft.getStatus() + "; only a draft's short links change");
        }
        List<TemplateShortLinkRequestDto> wanted = links == null ? List.of()
                : links.stream().filter(Objects::nonNull).toList();

        List<String> released = new ArrayList<>();
        Iterator<WhatsappTemplateShortLink> it = draft.getShortLinks().iterator();
        while (it.hasNext()) {
            WhatsappTemplateShortLink row = it.next();
            boolean kept = wanted.stream().anyMatch(w -> sameLink(row, w));
            if (!kept) {
                released.add(row.getShortLinkId());
                it.remove();
            }
        }
        if (!released.isEmpty()) {
            flush.run();
        }
        for (TemplateShortLinkRequestDto w : wanted) {
            boolean present = draft.getShortLinks().stream().anyMatch(row -> sameLink(row, w));
            if (!present) {
                draft.addShortLink(row(draft, w));
            }
        }
        if (!released.isEmpty()) {
            log.info("Draft id={} dropped {} short link(s): {}", draft.getId(), released.size(), released);
        }
        return released;
    }

    /**
     * Refuses to edit a tracked template, or to turn tracking on by an edit. Usable outside a
     * transaction.
     */
    public void ensureEditable(Long templateId, List<TemplateShortLinkRequestDto> requested) {
        if (repository.existsByTemplateId(templateId)) {
            throw new InvalidTemplateStateException("Template id=" + templateId
                    + " has click tracking and cannot be edited; create a new template instead");
        }
        if (requested != null && !requested.isEmpty()) {
            throw new InvalidTemplateStateException("Click tracking cannot be added by editing template id="
                    + templateId + "; create a new template with tracking on");
        }
    }

    private static boolean sameLink(WhatsappTemplateShortLink row, TemplateShortLinkRequestDto w) {
        return row.isAt(w.card(), w.getButtonIndex())
                && row.getShortLinkId() != null
                && row.getShortLinkId().equalsIgnoreCase(w.getShortLinkId())
                && Objects.equals(row.getOriginalUrl(), w.getOriginalUrl());
    }

    private static WhatsappTemplateShortLink row(WhatsappTemplate template, TemplateShortLinkRequestDto link) {
        return WhatsappTemplateShortLink.builder()
                .projectId(template.getProjectId())
                .cardIndex(link.card())
                .buttonIndex(link.getButtonIndex())
                .shortLinkId(link.getShortLinkId().toLowerCase(Locale.ROOT))
                .originalUrl(link.getOriginalUrl())
                .build();
    }
}
