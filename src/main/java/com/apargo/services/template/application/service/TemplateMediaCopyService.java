package com.apargo.services.template.application.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.apargo.services.template.api.request.SyncTemplateRequest;
import com.apargo.services.template.application.dto.TenantScope;
import com.apargo.services.template.application.dto.client.AccessTokenIdentifier;
import com.apargo.services.template.application.dto.client.FacebookApiResponse;
import com.apargo.services.template.application.mapper.TemplateSyncMapper;
import com.apargo.services.template.application.port.out.FacebookTemplateSyncPort;
import com.apargo.services.template.application.port.out.WabaCredentialPort;
import com.apargo.services.template.common.constant.MetaGraph;
import com.apargo.services.template.common.util.helper.FacebookJsonMapper;
import com.apargo.services.template.domain.enums.CardComponentFormat;
import com.apargo.services.template.domain.enums.CardComponentType;
import com.apargo.services.template.domain.enums.ComponentFormat;
import com.apargo.services.template.domain.enums.ComponentType;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselCard;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselCardComponent;
import com.apargo.services.template.domain.model.WhatsappTemplateComponent;
import com.apargo.services.template.domain.service.TemplateCommandService;
import com.apargo.services.template.domain.service.TemplateQueryService;
import com.apargo.services.template.infrastructure.config.MediaSyncThreadPoolConfig;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.extern.slf4j.Slf4j;

/**
 * Keeps our own copy of an approved template's header and carousel-card media.
 *
 * <h2>Why</h2>
 * A campaign that attaches no media falls back to this copy ({@code media_url}). Before this
 * service only the Facebook sync filled it, and only for templates it imported, so every media
 * template created through our API had none and its campaigns were refused with
 * {@code CAMPAIGN_MEDIA_MISSING}.
 *
 * <h2>Where the bytes come from</h2>
 * Not from what we stored at create: there {@code example.header_handle} is Meta's upload handle
 * ({@code 4:...}), which cannot be downloaded. Once a template is approved, Meta's own GET returns
 * a downloadable URL in the same field. This service reads it, maps Meta's template the way the
 * sync does, re-hosts its media through {@link MediaSyncService}, and writes the resulting URLs
 * onto the slots of the stored template that have none.
 *
 * <h2>When it runs</h2>
 * <ul>
 *   <li>after the APPROVED webhook commits ({@link #copyAfterCommit})</li>
 *   <li>during every manual sync, for approved templates still without a copy: this is the
 *       backfill for templates approved before this service existed, and the retry for any
 *       copy that failed</li>
 * </ul>
 *
 * <h2>No long transaction</h2>
 * Fetching and re-hosting take seconds. The template is read in one short transaction, the
 * network work runs outside any, and the URLs are written in a second short one that only fills
 * slots still empty, so a copy that raced another write cannot overwrite it.
 */
@Service
@Slf4j
public class TemplateMediaCopyService {

    private final TemplateQueryService queryService;
    private final TemplateCommandService commandService;
    private final WabaCredentialPort credentialPort;
    private final FacebookTemplateSyncPort facebookPort;
    private final TemplateSyncMapper syncMapper;
    private final MediaSyncService mediaSyncService;
    private final TransactionTemplate tx;
    private final Executor executor;

    public TemplateMediaCopyService(
            TemplateQueryService queryService,
            TemplateCommandService commandService,
            WabaCredentialPort credentialPort,
            FacebookTemplateSyncPort facebookPort,
            TemplateSyncMapper syncMapper,
            MediaSyncService mediaSyncService,
            PlatformTransactionManager transactionManager,
            // The sync pool, not the media pool: MediaSyncService joins on downloads it runs on the
            // media pool, so the caller must not be one of that pool's threads.
            @Qualifier(MediaSyncThreadPoolConfig.TEMPLATE_SYNC_EXECUTOR) Executor executor) {
        this.queryService = queryService;
        this.commandService = commandService;
        this.credentialPort = credentialPort;
        this.facebookPort = facebookPort;
        this.syncMapper = syncMapper;
        this.mediaSyncService = mediaSyncService;
        this.tx = new TransactionTemplate(transactionManager);
        this.executor = executor;
    }

    // ── Entry points ──

    /**
     * Copies the template's media in the background once the caller's transaction commits, so the
     * copy reads the approved row and never holds the webhook's transaction open. Best effort: a
     * failure is logged, and the next manual sync retries it.
     */
    public void copyAfterCommit(Long templateId, Long projectId) {
        Runnable submit = () -> {
            try {
                executor.execute(() -> copyQuietly(templateId, projectId));
            } catch (TaskRejectedException ex) {
                log.warn("[MEDIA-COPY] templateId={} not queued, pool full - the next sync will copy it",
                        templateId);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit.run();
                }
            });
        } else {
            submit.run();
        }
    }

    /**
     * Copies media for every approved template of this project and WABA that still lacks it,
     * using templates the sync has just fetched from Meta. Runs on the sync's own thread.
     *
     * @return how many templates got at least one slot filled
     */
    public int copyMissingForProject(Long projectId, String wabaId, List<SyncTemplateRequest> onMeta) {
        List<Long> ids = queryService.findApprovedIdsMissingMediaCopy(projectId, wabaId);
        if (ids.isEmpty()) {
            return 0;
        }
        Map<String, SyncTemplateRequest> byMetaId = new HashMap<>();
        for (SyncTemplateRequest t : onMeta) {
            if (t.getMetaTemplateId() != null) {
                byMetaId.put(t.getMetaTemplateId(), t);
            }
        }
        log.info("[MEDIA-COPY] {} approved template(s) without a media copy in projectId={} - copying",
                ids.size(), projectId);

        int copied = 0;
        for (Long id : ids) {
            try {
                if (copy(id, projectId, byMetaId::get) > 0) {
                    copied++;
                }
            } catch (RuntimeException ex) {
                // One template must not stop the rest, or the sync that called us.
                log.warn("[MEDIA-COPY] templateId={} copy failed: {}", id, ex.getMessage());
            }
        }
        log.info("[MEDIA-COPY] projectId={} copied media for {}/{} template(s)", projectId, copied, ids.size());
        return copied;
    }

    // ── Core ──

    private void copyQuietly(Long templateId, Long projectId) {
        try {
            copy(templateId, projectId, null);
        } catch (RuntimeException ex) {
            log.warn("[MEDIA-COPY] templateId={} copy failed, the next sync retries it: {}",
                    templateId, ex.getMessage(), ex);
        }
    }

    /**
     * @param onMeta finds Meta's copy of the template by Meta id; null to ask Meta for it
     * @return how many slots were filled
     */
    int copy(Long templateId, Long projectId, Function<String, SyncTemplateRequest> onMeta) {
        // Phase 1: read, short transaction.
        Target target = tx.execute(status -> {
            WhatsappTemplate t = queryService.getDetailByIdAndProject(templateId, projectId);
            int missing = countMissing(t);
            return missing == 0 ? null
                    : new Target(t.getOrganizationId(), t.getWabaId(), t.getName(), t.getLanguage(),
                            t.getMetaTemplateId(), missing);
        });
        if (target == null) {
            return 0;
        }
        if (target.metaTemplateId() == null || target.metaTemplateId().isBlank()) {
            log.warn("[MEDIA-COPY] templateId={} has no Meta id yet - nothing to copy from", templateId);
            return 0;
        }

        // Phase 2: network, no transaction.
        SyncTemplateRequest metaTemplate = onMeta != null
                ? onMeta.apply(target.metaTemplateId())
                : fetchFromMeta(target, projectId).orElse(null);
        if (metaTemplate == null) {
            log.warn("[MEDIA-COPY] templateId={} metaId={} not found on Meta - nothing to copy",
                    templateId, target.metaTemplateId());
            return 0;
        }

        WhatsappTemplate copy = syncMapper.fromFacebookTemplate(
                metaTemplate, projectId, target.organizationId(), target.wabaId());
        mediaSyncService.resolveMediaForTemplate(copy, target.organizationId(), projectId, target.wabaId());

        String headerUrl = headerUrl(copy);
        Map<Integer, String> cardUrls = cardUrls(copy);
        if (headerUrl == null && cardUrls.isEmpty()) {
            log.warn("[MEDIA-COPY] templateId={} - no media could be re-hosted from Meta", templateId);
            return 0;
        }

        // Phase 3: write, short transaction, only into slots still empty.
        Integer filled = tx.execute(status -> {
            WhatsappTemplate t = queryService.getDetailByIdAndProject(templateId, projectId);
            int n = fill(t, headerUrl, cardUrls);
            if (n > 0) {
                commandService.save(t);
            }
            return n;
        });
        int result = filled == null ? 0 : filled;
        log.info("[MEDIA-COPY] templateId={} name={} filled {}/{} media slot(s)",
                templateId, target.name(), result, target.missing());
        return result;
    }

    private Optional<SyncTemplateRequest> fetchFromMeta(Target target, Long projectId) {
        AccessTokenIdentifier credentials = credentialPort.getWhatsappAccountWabaAccessToken(
                target.wabaId(), new TenantScope(target.organizationId(), projectId));

        FacebookApiResponse<JsonNode> response = facebookPort.getAllTemplates(
                target.wabaId(), credentials.getAccessToken(),
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(target.name()), Optional.empty(), Optional.empty());

        if (response == null || !response.isSuccess() || response.getData() == null) {
            log.warn("[MEDIA-COPY] Meta lookup failed for metaId={}: {}", target.metaTemplateId(),
                    response != null ? response.getErrorMessage() : "null response");
            return Optional.empty();
        }

        // Meta's name filter is not exact; the id is.
        for (JsonNode node : response.getData().path(MetaGraph.Fields.DATA)) {
            if (target.metaTemplateId().equals(node.path(MetaGraph.Fields.ID).asText(null))) {
                try {
                    // Meta is snake_case: the same mapper the sync uses, see FacebookJsonMapper.
                    return Optional.of(FacebookJsonMapper.mapper().treeToValue(node, SyncTemplateRequest.class));
                } catch (Exception ex) {
                    log.warn("[MEDIA-COPY] metaId={} could not be parsed: {}", target.metaTemplateId(), ex.getMessage());
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    // ── Slots ──

    /** Media slots with no copy: the media header, and each media carousel card's header. */
    static int countMissing(WhatsappTemplate t) {
        int missing = 0;
        if (t.getComponents() == null) {
            return 0;
        }
        for (WhatsappTemplateComponent comp : t.getComponents()) {
            if (isMediaHeader(comp) && isBlank(comp.getMediaUrl())) {
                missing++;
            }
            for (WhatsappTemplateCarouselCardComponent cc : cardHeaders(comp).values()) {
                if (isBlank(cc.getMediaUrl())) {
                    missing++;
                }
            }
        }
        return missing;
    }

    /** Fills empty slots of {@code t} from the re-hosted URLs. */
    static int fill(WhatsappTemplate t, String headerUrl, Map<Integer, String> cardUrls) {
        int filled = 0;
        if (t.getComponents() == null) {
            return 0;
        }
        for (WhatsappTemplateComponent comp : t.getComponents()) {
            if (headerUrl != null && isMediaHeader(comp) && isBlank(comp.getMediaUrl())) {
                comp.setMediaUrl(headerUrl);
                filled++;
            }
            for (Map.Entry<Integer, WhatsappTemplateCarouselCardComponent> e : cardHeaders(comp).entrySet()) {
                String url = cardUrls.get(e.getKey());
                if (url != null && isBlank(e.getValue().getMediaUrl())) {
                    e.getValue().setMediaUrl(url);
                    filled++;
                }
            }
        }
        return filled;
    }

    private static String headerUrl(WhatsappTemplate copy) {
        if (copy.getComponents() == null) {
            return null;
        }
        for (WhatsappTemplateComponent comp : copy.getComponents()) {
            if (isMediaHeader(comp) && !isBlank(comp.getMediaUrl())) {
                return comp.getMediaUrl();
            }
        }
        return null;
    }

    private static Map<Integer, String> cardUrls(WhatsappTemplate copy) {
        Map<Integer, String> urls = new HashMap<>();
        if (copy.getComponents() == null) {
            return urls;
        }
        for (WhatsappTemplateComponent comp : copy.getComponents()) {
            cardHeaders(comp).forEach((index, cc) -> {
                if (!isBlank(cc.getMediaUrl())) {
                    urls.put(index, cc.getMediaUrl());
                }
            });
        }
        return urls;
    }

    /** Each media card's header component, by the card's 0-based index. */
    private static Map<Integer, WhatsappTemplateCarouselCardComponent> cardHeaders(WhatsappTemplateComponent comp) {
        Map<Integer, WhatsappTemplateCarouselCardComponent> headers = new HashMap<>();
        if (comp.getCarouselCards() == null) {
            return headers;
        }
        for (WhatsappTemplateCarouselCard card : comp.getCarouselCards()) {
            if (card.getCardIndex() == null || card.getCardComponents() == null) {
                continue;
            }
            for (WhatsappTemplateCarouselCardComponent cc : card.getCardComponents()) {
                if (cc.getComponentType() == CardComponentType.HEADER && isMediaFormat(cc.getFormat())) {
                    headers.put(card.getCardIndex(), cc);
                }
            }
        }
        return headers;
    }

    private static boolean isMediaHeader(WhatsappTemplateComponent comp) {
        ComponentFormat f = comp.getFormat();
        return comp.getComponentType() == ComponentType.HEADER
                && (f == ComponentFormat.IMAGE || f == ComponentFormat.VIDEO || f == ComponentFormat.DOCUMENT);
    }

    private static boolean isMediaFormat(CardComponentFormat f) {
        return f == CardComponentFormat.IMAGE || f == CardComponentFormat.VIDEO || f == CardComponentFormat.DOCUMENT;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private record Target(Long organizationId, String wabaId, String name, String language,
            String metaTemplateId, int missing) {
    }
}
