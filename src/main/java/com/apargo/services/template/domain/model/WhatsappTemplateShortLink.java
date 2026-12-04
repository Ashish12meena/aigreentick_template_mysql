package com.apargo.services.template.domain.model;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A click-tracking short link on one URL button of a template (doc 84 §4.3).
 *
 * <p>The button's approved URL is {@code <short-domain>/s/<code>/{{1}}}; clicks on it go
 * through the short-link service (chatbot-integration), which owns the link itself. This row only
 * records which link sits on which button, so the sender knows the button is tracked.
 *
 * <h2>Keyed by position, not by button row</h2>
 * {@code (cardIndex, buttonIndex)} uses the same convention as {@link WhatsappTemplateVariable}:
 * {@code cardIndex = -1} for a top-level button. Not a foreign key to the button row, because a
 * draft update rebuilds every button row with a new id.
 *
 * <h2>Written once</h2>
 * Rows are written when the template is created. Only a DRAFT's rows are ever replaced; a tracked
 * template is never edited after submission, and a soft delete leaves the rows in place, because
 * messages already delivered still carry the link.
 *
 * <p>Table: db doc 84 {@code 84-click-tracking-template-db.sql}. Prod runs
 * {@code ddl-auto: validate}, so the column definitions here must match that script.
 */
@Entity
@Table(name = "whatsapp_template_short_links", uniqueConstraints = {
        @UniqueConstraint(name = "uk_tsl_template_button", columnNames = { "template_id", "card_index", "button_index" }),
        @UniqueConstraint(name = "uk_tsl_short_link", columnNames = { "short_link_id" })
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WhatsappTemplateShortLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "template_id", nullable = false)
    private WhatsappTemplate template;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    /** -1 for a top-level button, else the carousel card's position. */
    @Column(name = "card_index", nullable = false)
    @Builder.Default
    private Integer cardIndex = -1;

    @Column(name = "button_index", nullable = false)
    private Integer buttonIndex;

    /** {@code short_links.uuid} in the short-link service. No foreign key: another service. */
    @Column(name = "short_link_id", nullable = false, columnDefinition = "CHAR(36)")
    private String shortLinkId;

    /** Where the short link redirects, as the builder sent it. For display only; Meta never sees it. */
    @Column(name = "original_url", length = 2048)
    private String originalUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    /** True when this row is the link on the given button. */
    public boolean isAt(int card, int button) {
        return cardIndex != null && cardIndex == card && buttonIndex != null && buttonIndex == button;
    }
}
