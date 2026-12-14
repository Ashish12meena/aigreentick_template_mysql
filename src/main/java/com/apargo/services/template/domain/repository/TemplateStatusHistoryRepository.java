package com.apargo.services.template.domain.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.apargo.services.template.domain.model.TemplateStatusHistory;

/** Append-only history of template status, quality and category (doc 98 task 1.2). */
@Repository
public interface TemplateStatusHistoryRepository extends JpaRepository<TemplateStatusHistory, Long> {

    /** One project's changes in {@code [from, to)}, oldest first, by {@code idx_project_changed}. */
    java.util.List<TemplateStatusHistory> findByProjectIdAndChangedAtGreaterThanEqualAndChangedAtLessThanOrderByChangedAtAscIdAsc(
            Long projectId, java.time.Instant from, java.time.Instant to);

    /**
     * One page of a template's changes, newest first (doc 98 task 3.3), by {@code idx_template_changed}
     * read backwards. Every bound is always sent (the caller fills open ends with far dates), so the
     * plan never depends on which filters a request used. Strictly after the cursor
     * {@code (beforeAt, beforeId)}; pass {@code size + 1} as the page size to learn whether more follow.
     */
    @org.springframework.data.jpa.repository.Query("""
            SELECT h FROM TemplateStatusHistory h
            WHERE h.templateId = :templateId
              AND h.changeType IN :changeTypes
              AND h.changedAt >= :from AND h.changedAt < :to
              AND (h.changedAt < :beforeAt OR (h.changedAt = :beforeAt AND h.id < :beforeId))
            ORDER BY h.changedAt DESC, h.id DESC""")
    java.util.List<TemplateStatusHistory> findHistoryPage(
            @org.springframework.data.repository.query.Param("templateId") Long templateId,
            @org.springframework.data.repository.query.Param("changeTypes") java.util.Collection<String> changeTypes,
            @org.springframework.data.repository.query.Param("from") java.time.Instant from,
            @org.springframework.data.repository.query.Param("to") java.time.Instant to,
            @org.springframework.data.repository.query.Param("beforeAt") java.time.Instant beforeAt,
            @org.springframework.data.repository.query.Param("beforeId") Long beforeId,
            org.springframework.data.domain.Pageable page);
}
