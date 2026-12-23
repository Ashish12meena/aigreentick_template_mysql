package com.apargo.services.template.domain.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.domain.Page;

import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.SystemTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplate;

/**
 * Read-only operations on WhatsApp templates.
 */
public interface TemplateQueryService {

    WhatsappTemplate getByIdAndProject(Long id, Long projectId);

    WhatsappTemplate getByNameLanguageAndWaba(Long projectId, String name, String language, String wabaAccountId);

    WhatsappTemplate getDraftByIdAndProject(Long id, Long projectId);

    /**
     * @param wabaId     Meta's WABA id, or null for every WABA of the project
     * @param needsInput see {@link WhatsappTemplate#needsInput()}; null = no condition
     */
    Page<WhatsappTemplate> listByProject(
            Long projectId, TemplateStatus status, TemplateCategory category,
            String search, String wabaId, Boolean needsInput, int page, int size, String sortBy, String sortDir);

    /** True if another LIVE template (not DRAFT / FAILED / deleted) uses this name on the WABA. */
    boolean existsLive(String wabaId, String name, String language, Long excludeTemplateId);

    /** SUBMITTED templates whose Meta outcome was not recorded before {@code cutoff}. */
    List<WhatsappTemplate> findStuckSubmitted(Instant cutoff, int limit);

    /** A live row for this name with no Meta id yet (an unresolved SUBMITTED row). */
    Optional<WhatsappTemplate> findLiveWithoutMetaId(String wabaId, String name, String language);

    Set<String> findSyncedMetaIds(Long projectId, String wabaAccountId);

    List<WhatsappTemplate> findAllByMetaIds(Set<String> metaIds, Long projectId);

    /** Approved templates of this project and WABA with a media slot that has no copy of its media, or no authentication text. */
    List<Long> findApprovedIdsMissingMediaCopy(Long projectId, String wabaId);

    /** Rows for one Meta template id in any project; empty for a blank id. */
    List<WhatsappTemplate> findAllByMetaId(String metaTemplateId);

    long countActiveByProject(Long projectId);

    WhatsappTemplate getDetailByIdAndProject(Long id, Long projectId);

    // ── Template Library (system templates, not project-scoped) ──

    /** An active library template; 404 {@code SYSTEM_TEMPLATE_NOT_FOUND} if missing or inactive. */
    SystemTemplate getActiveSystemTemplate(Long id);

    /** A library template in any state (maintenance path); 404 if missing. */
    SystemTemplate getSystemTemplate(Long id);

    Page<SystemTemplate> listActiveSystemTemplates(
            TemplateCategory category, String language, String search,
            int page, int size, String sortBy, String sortDir);

    boolean existsSystemTemplate(String name, String language, Long excludeId);
}
