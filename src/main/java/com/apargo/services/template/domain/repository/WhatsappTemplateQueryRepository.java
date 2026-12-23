package com.apargo.services.template.domain.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.apargo.services.template.domain.enums.ComponentFormat;
import com.apargo.services.template.domain.enums.ComponentType;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.WhatsappTemplate;

/**
 * Read-only queries for WhatsApp templates.
 * All finder/search operations live here — no mutations.
 */
@Repository
public interface WhatsappTemplateQueryRepository extends JpaRepository<WhatsappTemplate, Long> {

        // ── Single-record lookups ──

        Optional<WhatsappTemplate> findByIdAndProjectId(Long id, Long projectId);

        Optional<WhatsappTemplate> findByProjectIdAndNameAndLanguageAndWabaId(
                        Long projectId, String name, String language, String wabaId);

                        
        @Query("select t from WhatsappTemplate t left join fetch t.components where t.id = :id and t.projectId = :projectId")
        Optional<WhatsappTemplate> findDetailByIdAndProjectId(@Param("id") Long id, @Param("projectId") Long projectId);

        // ── Existence checks ──

        boolean existsByProjectIdAndNameAndLanguageAndWabaIdAndStatusNot(
                        Long projectId, String name, String language, String wabaId, TemplateStatus excludedStatus);

        // ── Paginated listing with filters ──

        /**
         * The template list. {@code needsInput} is {@link WhatsappTemplate#needsInput()} in SQL: a
         * variable, a header of a {@code mediaHeaderFormats} format, or a carousel. Null = no
         * condition. {@code wabaId} (Meta's) narrows to one WABA; null = every WABA of the project.
         */
        @Query("""
                        SELECT t FROM WhatsappTemplate t
                        WHERE t.projectId = :projectId
                          AND (:status IS NULL OR t.status = :status)
                          AND (:category IS NULL OR t.category = :category)
                          AND (:search IS NULL OR LOWER(t.name) LIKE LOWER(CONCAT('%', :search, '%')))
                          AND (:wabaId IS NULL OR t.wabaId = :wabaId)
                          AND (:needsInput IS NULL
                               OR (:needsInput = TRUE AND (
                                     EXISTS (SELECT 1 FROM WhatsappTemplateVariable v WHERE v.template = t)
                                     OR EXISTS (SELECT 1 FROM WhatsappTemplateComponent c WHERE c.template = t
                                                AND (c.componentType = :carousel
                                                     OR (c.componentType = :header
                                                         AND c.format IN :mediaHeaderFormats)))))
                               OR (:needsInput = FALSE
                                   AND NOT EXISTS (SELECT 1 FROM WhatsappTemplateVariable v WHERE v.template = t)
                                   AND NOT EXISTS (SELECT 1 FROM WhatsappTemplateComponent c WHERE c.template = t
                                                   AND (c.componentType = :carousel
                                                        OR (c.componentType = :header
                                                            AND c.format IN :mediaHeaderFormats)))))
                        """)
        Page<WhatsappTemplate> findAllByFilters(
                        @Param("projectId") Long projectId,
                        @Param("status") TemplateStatus status,
                        @Param("category") TemplateCategory category,
                        @Param("search") String search,
                        @Param("wabaId") String wabaId,
                        @Param("needsInput") Boolean needsInput,
                        @Param("carousel") ComponentType carousel,
                        @Param("header") ComponentType header,
                        @Param("mediaHeaderFormats") Collection<ComponentFormat> mediaHeaderFormats,
                        Pageable pageable);

        /** {@link #findAllByFilters} with the {@code needsInput} rule's constants filled in. */
        default Page<WhatsappTemplate> findAllByFilters(
                        Long projectId, TemplateStatus status, TemplateCategory category, String search,
                        String wabaId, Boolean needsInput, Pageable pageable) {
                return findAllByFilters(projectId, status, category, search, wabaId, needsInput,
                                ComponentType.CAROUSEL, ComponentType.HEADER,
                                WhatsappTemplate.MEDIA_HEADER_FORMATS, pageable);
        }

        // ── Sync-related lookups ──

        @Query("""
                        SELECT t.metaTemplateId FROM WhatsappTemplate t
                        WHERE t.projectId = :projectId
                          AND t.wabaId = :wabaId
                          AND t.status <> 'DRAFT'
                          AND t.metaTemplateId IS NOT NULL
                        """)
        Set<String> findMetaIdsByProjectAndWabaExcludingDrafts(
                        @Param("projectId") Long projectId,
                        @Param("wabaId") String wabaId);

        List<WhatsappTemplate> findAllByMetaTemplateIdInAndProjectId(
                        Set<String> metaTemplateIds, Long projectId);

        /**
         * Approved templates of one project and WABA with a media header, or a media carousel
         * card, that has no copy of its media ({@code media_url}), and approved AUTHENTICATION
         * templates whose BODY or FOOTER lacks the text Meta writes. The media copy fills these.
         */
        @Query("""
                        SELECT DISTINCT t.id FROM WhatsappTemplate t
                        JOIN t.components c
                        LEFT JOIN c.carouselCards card
                        LEFT JOIN card.cardComponents cc
                        WHERE t.projectId = :projectId
                          AND t.wabaId = :wabaId
                          AND t.status = 'APPROVED'
                          AND ((c.componentType = 'HEADER'
                                AND c.format IN ('IMAGE', 'VIDEO', 'DOCUMENT')
                                AND (c.mediaUrl IS NULL OR c.mediaUrl = ''))
                            OR (cc.componentType = 'HEADER'
                                AND cc.format IN ('IMAGE', 'VIDEO', 'DOCUMENT')
                                AND (cc.mediaUrl IS NULL OR cc.mediaUrl = ''))
                            OR (t.category = 'AUTHENTICATION'
                                AND c.componentType IN ('BODY', 'FOOTER')
                                AND (c.text IS NULL OR c.text = '')))
                        """)
        List<Long> findApprovedIdsMissingMediaCopy(
                        @Param("projectId") Long projectId,
                        @Param("wabaId") String wabaId);

        /**
         * Every live row for one Meta template, across projects; used by the
         * Meta webhook consumer, which knows only Meta's id.
         */
        List<WhatsappTemplate> findAllByMetaTemplateId(String metaTemplateId);

        // ── Counts ──

        long countByProjectIdAndDeletedAtIsNull(Long projectId);

        /**
         * Identity is (wabaId, name, language); projectId is applied as a tenancy
         * filter so one project cannot read another's template even on the same WABA.
         *
         * <p>Only the LIVE row is unique ({@code uk_waba_template_live}); DRAFT and FAILED
         * rows with the same name and language may sit beside it. So this takes the first
         * row, the live one if there is one ({@code live_flag} 1 sorts before NULL in
         * descending order), else the newest. A plain single-result finder threw
         * {@code NonUniqueResultException} on such duplicates and answered 500.
         */
        Optional<WhatsappTemplate> findFirstByWabaIdAndNameAndLanguageAndProjectIdOrderByLiveFlagDescIdDesc(
                        String wabaId, String name, String language, Long projectId);

        // ── Existence checks ──

        /**
         * Duplicate check at WABA scope — deliberately NOT filtered by project,
         * because Meta rejects a duplicate (waba, name, language) regardless of
         * which project of ours created it.
         *
         * Only LIVE rows count: pass the non-live statuses (DRAFT, FAILED) in
         * {@code notLiveStatuses}. This mirrors uk_waba_template_live, which is
         * the real guarantee; this query exists to give a clean 409 message
         * before the insert instead of a constraint violation.
         *
         * {@code excludeTemplateId} lets the draft-update / draft-submit paths
         * ignore the row they are acting on; pass null on create.
         *
         * Soft-deleted rows are excluded by @SQLRestriction on the entity.
         */
        @Query("""
                        SELECT COUNT(t) > 0 FROM WhatsappTemplate t
                        WHERE t.wabaId = :wabaId
                          AND t.name = :name
                          AND t.language = :language
                          AND t.status NOT IN :notLiveStatuses
                          AND (:excludeTemplateId IS NULL OR t.id <> :excludeTemplateId)
                        """)
        boolean existsLiveDuplicate(
                        @Param("wabaId") String wabaId,
                        @Param("name") String name,
                        @Param("language") String language,
                        @Param("notLiveStatuses") Collection<TemplateStatus> notLiveStatuses,
                        @Param("excludeTemplateId") Long excludeTemplateId);

        /**
         * Templates stuck in SUBMITTED: the Meta call was made but its outcome
         * was never recorded (timeout, crash, DB error after Meta accepted).
         * Oldest first so a backlog drains in order.
         */
        @Query("""
                        SELECT t FROM WhatsappTemplate t
                        WHERE t.status = com.apargo.services.template.domain.enums.TemplateStatus.SUBMITTED
                          AND t.updatedAt < :cutoff
                        ORDER BY t.updatedAt ASC
                        """)
        List<WhatsappTemplate> findSubmittedUpdatedBefore(
                        @Param("cutoff") Instant cutoff,
                        Pageable pageable);

        /**
         * A live local row for this name that has no Meta id yet — i.e. a
         * SUBMITTED row whose Meta outcome was never recorded. Used by sync to
         * adopt that row instead of inserting a second live row for the same
         * Meta template.
         */
        @Query("""
                        SELECT t FROM WhatsappTemplate t
                        WHERE t.wabaId = :wabaId
                          AND t.name = :name
                          AND t.language = :language
                          AND t.metaTemplateId IS NULL
                          AND t.status NOT IN :notLiveStatuses
                        """)
        List<WhatsappTemplate> findLiveWithoutMetaId(
                        @Param("wabaId") String wabaId,
                        @Param("name") String name,
                        @Param("language") String language,
                        @Param("notLiveStatuses") Collection<TemplateStatus> notLiveStatuses);
}