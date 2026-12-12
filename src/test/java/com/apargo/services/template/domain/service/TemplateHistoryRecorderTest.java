package com.apargo.services.template.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateQualityRating;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.TemplateStatusHistory;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.repository.TemplateStatusHistoryRepository;

class TemplateHistoryRecorderTest {

    private final TemplateStatusHistoryRepository repository = mock(TemplateStatusHistoryRepository.class);
    private final TemplateHistoryRecorder recorder = new TemplateHistoryRecorder(repository);

    @Test
    void aStatusChangeWritesOneRowWithMetasReason() {
        WhatsappTemplate t = template(TemplateStatus.PAUSED);

        recorder.recordStatus(t, TemplateStatus.APPROVED, "LOW_QUALITY");

        TemplateStatusHistory row = onlyRow();
        assertThat(row.getTemplateId()).isEqualTo(7L);
        assertThat(row.getProjectId()).isEqualTo(101L);
        assertThat(row.getChangeType()).isEqualTo("STATUS");
        assertThat(row.getValueBefore()).isEqualTo("APPROVED");
        assertThat(row.getValueAfter()).isEqualTo("PAUSED");
        assertThat(row.getReason()).isEqualTo("LOW_QUALITY");
        assertThat(row.getChangedAt()).isNotNull();
    }

    @Test
    void theSameStatusAgainWritesNothing() {
        recorder.recordStatus(template(TemplateStatus.APPROVED), TemplateStatus.APPROVED, "NONE");

        verify(repository, never()).save(any());
    }

    @Test
    void aRejectionWithoutAReasonTakesTheRowsRejectionReason() {
        WhatsappTemplate t = template(TemplateStatus.REJECTED);
        t.setRejectionReason("INVALID_FORMAT");

        recorder.recordStatus(t, TemplateStatus.PENDING, null);

        assertThat(onlyRow().getReason()).isEqualTo("INVALID_FORMAT");
    }

    @Test
    void anApprovalKeepsNoStaleReason() {
        WhatsappTemplate t = template(TemplateStatus.APPROVED);
        t.setRejectionReason("left over");

        recorder.recordStatus(t, TemplateStatus.PENDING, null);

        assertThat(onlyRow().getReason()).isNull();
    }

    @Test
    void aLongReasonIsCutToTheColumn() {
        WhatsappTemplate t = template(TemplateStatus.FAILED);

        recorder.recordStatus(t, TemplateStatus.SUBMITTED, "x".repeat(1500));

        assertThat(onlyRow().getReason()).hasSize(TemplateStatusHistory.REASON_LENGTH);
    }

    @Test
    void theFirstSyncOfAnOldImportIsNotAnApproval() {
        recorder.recordStatus(template(TemplateStatus.APPROVED), TemplateStatus.NEW_CREATED, null);

        verify(repository, never()).save(any());
    }

    @Test
    void aTemplateCreatedHereRecordsItsFirstStatus() {
        recorder.recordCreated(template(TemplateStatus.SUBMITTED));

        TemplateStatusHistory row = onlyRow();
        assertThat(row.getChangeType()).isEqualTo("STATUS");
        assertThat(row.getValueBefore()).isNull();
        assertThat(row.getValueAfter()).isEqualTo("SUBMITTED");
    }

    @Test
    void categoryAndQualityChangesGetTheirOwnType() {
        WhatsappTemplate t = template(TemplateStatus.APPROVED);
        t.setCategory(TemplateCategory.MARKETING);
        t.setQualityRating(TemplateQualityRating.RED);

        recorder.recordCategory(t, TemplateCategory.UTILITY);
        recorder.recordQuality(t, TemplateQualityRating.GREEN);

        List<TemplateStatusHistory> rows = rows(2);
        assertThat(rows).extracting(TemplateStatusHistory::getChangeType).containsExactly("CATEGORY", "QUALITY");
        assertThat(rows).extracting(TemplateStatusHistory::getValueBefore).containsExactly("UTILITY", "GREEN");
        assertThat(rows).extracting(TemplateStatusHistory::getValueAfter).containsExactly("MARKETING", "RED");
    }

    @Test
    void statusAndCategoryTogetherWriteOneRowPerChangedField() {
        WhatsappTemplate t = template(TemplateStatus.PENDING);
        t.setCategory(TemplateCategory.MARKETING);

        recorder.recordStatusAndCategory(t, TemplateStatus.SUBMITTED, TemplateCategory.UTILITY, null);
        assertThat(rows(2)).extracting(TemplateStatusHistory::getChangeType).containsExactly("STATUS", "CATEGORY");
    }

    @Test
    void nothingChangedWritesNothing() {
        WhatsappTemplate t = template(TemplateStatus.APPROVED);
        t.setCategory(TemplateCategory.UTILITY);
        t.setQualityRating(TemplateQualityRating.GREEN);

        recorder.recordStatusAndCategory(t, TemplateStatus.APPROVED, TemplateCategory.UTILITY, null);
        recorder.recordQuality(t, TemplateQualityRating.GREEN);

        verify(repository, never()).save(any());
    }

    static WhatsappTemplate template(TemplateStatus status) {
        WhatsappTemplate t = new WhatsappTemplate();
        t.setId(7L);
        t.setProjectId(101L);
        t.setOrganizationId(55L);
        t.setStatus(status);
        return t;
    }

    private TemplateStatusHistory onlyRow() {
        return rows(1).get(0);
    }

    private List<TemplateStatusHistory> rows(int expected) {
        ArgumentCaptor<TemplateStatusHistory> captor = ArgumentCaptor.forClass(TemplateStatusHistory.class);
        verify(repository, times(expected)).save(captor.capture());
        return captor.getAllValues();
    }
}
