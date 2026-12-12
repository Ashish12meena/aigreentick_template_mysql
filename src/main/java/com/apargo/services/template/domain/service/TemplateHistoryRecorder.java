package com.apargo.services.template.domain.service;

import java.time.Instant;
import java.util.Objects;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateQualityRating;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.TemplateStatusHistory;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.repository.TemplateStatusHistoryRepository;

import lombok.RequiredArgsConstructor;

/**
 * Writes {@code template_status_history} (doc 98 task 1.2): one row per change
 * of a template's status, quality rating or category. Feeds the
 * template-approvals analytics (task 2.5) and a template's history list.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A row only when the value really changed; a repeated webhook or a sync
 *       that finds nothing new writes nothing.</li>
 *   <li>Call it right after the change is written, inside the same
 *       transaction when the caller has one, so a rolled-back change leaves no
 *       row. It is not best-effort: a failed insert fails the change. Callers
 *       without a transaction (the template sync) get the row in its own
 *       transaction just after theirs.</li>
 *   <li>Every new writer of a template's status, quality or category must call
 *       it. Today: create, draft submit, Meta's answer to a submission, the
 *       reconciler (through {@link TemplateCommandService}), an edit, the
 *       three Meta webhooks and the sync.</li>
 * </ul>
 *
 * <h2>How the approval analytics read it</h2>
 * A submission is a STATUS row whose new value is SUBMITTED (a create or a
 * draft submit), or PENDING after APPROVED / REJECTED / PAUSED (an edit sent
 * back for review). Meta's answer is the next STATUS row.
 */
@Component
@Transactional
@RequiredArgsConstructor
public class TemplateHistoryRecorder {

    /** What changed; stored in {@code change_type}. */
    public enum Change { STATUS, QUALITY, CATEGORY }

    private final TemplateStatusHistoryRepository repository;

    /** A template created here: its first status, with no value before. */
    public void recordCreated(WhatsappTemplate created) {
        write(created, Change.STATUS, null, name(created.getStatus()), null);
    }

    /**
     * @param reason Meta's reason, if the caller has one that is not on the row;
     *               when {@code null} and the template is now REJECTED or FAILED,
     *               the row's rejection reason is used
     */
    public void recordStatus(WhatsappTemplate after, TemplateStatus before, String reason) {
        TemplateStatus now = after.getStatus();
        if (before == now || before == TemplateStatus.NEW_CREATED) {
            // NEW_CREATED is an old import placeholder, not a state Meta put the
            // template in: its first sync would read as a fresh approval.
            return;
        }
        if (reason == null && (now == TemplateStatus.REJECTED || now == TemplateStatus.FAILED)) {
            reason = after.getRejectionReason();
        }
        write(after, Change.STATUS, name(before), name(now), reason);
    }

    public void recordCategory(WhatsappTemplate after, TemplateCategory before) {
        if (before != after.getCategory()) {
            write(after, Change.CATEGORY, name(before), name(after.getCategory()), null);
        }
    }

    public void recordQuality(WhatsappTemplate after, TemplateQualityRating before) {
        if (before != after.getQualityRating()) {
            write(after, Change.QUALITY, name(before), name(after.getQualityRating()), null);
        }
    }

    /** Status (with Meta's reason) and category, as Meta's answer, a webhook or a sync changed them. */
    public void recordStatusAndCategory(WhatsappTemplate after, TemplateStatus statusBefore,
                                        TemplateCategory categoryBefore, String reason) {
        recordStatus(after, statusBefore, reason);
        recordCategory(after, categoryBefore);
    }

    private void write(WhatsappTemplate t, Change change, String before, String after, String reason) {
        if (Objects.equals(before, after)) {
            return;
        }
        repository.save(TemplateStatusHistory.builder()
                .templateId(t.getId())
                .projectId(t.getProjectId())
                .changeType(change.name())
                .valueBefore(before)
                .valueAfter(after)
                .reason(cut(reason))
                .changedAt(Instant.now())
                .build());
    }

    private static String cut(String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        return reason.length() <= TemplateStatusHistory.REASON_LENGTH
                ? reason
                : reason.substring(0, TemplateStatusHistory.REASON_LENGTH);
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
