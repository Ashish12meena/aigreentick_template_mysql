package com.apargo.services.template.domain.model;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One change to a template's status, quality rating or category (doc 98 task
 * 1.2, table T1). Rows are only ever added; nothing updates or deletes them.
 * Written by {@code TemplateHistoryRecorder}.
 *
 * <p>Values are enum names stored as text, so an enum constant added later
 * needs no schema change.
 */
@Entity
@Table(name = "template_status_history", indexes = {
        @Index(name = "idx_template_changed", columnList = "template_id, changed_at"),
        @Index(name = "idx_project_changed", columnList = "project_id, changed_at"),
        // System view (doc 107): every status change in a period, all projects.
        @Index(name = "idx_type_changed", columnList = "change_type, changed_at, template_id")
})
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TemplateStatusHistory {

    /** Longest value a value column holds. */
    public static final int VALUE_LENGTH = 30;
    /** Longest reason kept; Meta's text is cut there. */
    public static final int REASON_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "template_id", nullable = false, updatable = false)
    private Long templateId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private Long projectId;

    /** STATUS, QUALITY or CATEGORY ({@code TemplateHistoryRecorder.Change}). */
    @Column(name = "change_type", nullable = false, length = 10, updatable = false)
    private String changeType;

    /** NULL for a template's first status (when it was created here). */
    @Column(name = "value_before", length = VALUE_LENGTH, updatable = false)
    private String valueBefore;

    @Column(name = "value_after", length = VALUE_LENGTH, updatable = false)
    private String valueAfter;

    /** Meta's reason, when it gave one (rejection, pause, failed submission). */
    @Column(name = "reason", length = REASON_LENGTH, updatable = false)
    private String reason;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;
}
