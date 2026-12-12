package com.apargo.services.template.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.repository.SystemTemplateCommandRepository;
import com.apargo.services.template.domain.repository.WhatsappTemplateCommandRepository;
import com.apargo.services.template.domain.service.TemplateHistoryRecorder;
import com.apargo.services.template.domain.service.TemplateQueryService;

/** The submission steps record their status move in the same call (doc 98 task 1.2). */
class TemplateCommandServiceHistoryTest {

    private final WhatsappTemplateCommandRepository repo = mock(WhatsappTemplateCommandRepository.class);
    private final TemplateHistoryRecorder history = mock(TemplateHistoryRecorder.class);
    private final TemplateCommandServiceImpl service = new TemplateCommandServiceImpl(
            repo, mock(SystemTemplateCommandRepository.class), mock(TemplateQueryService.class), history);

    @Test
    void createRecordsTheFirstStatus() {
        WhatsappTemplate t = template(TemplateStatus.SUBMITTED);
        when(repo.save(t)).thenReturn(t);

        assertThat(service.create(t)).isSameAs(t);

        verify(history).recordCreated(t);
    }

    @Test
    void submittingADraftRecordsDraftToSubmitted() {
        WhatsappTemplate t = template(TemplateStatus.DRAFT);
        when(repo.transitionStatus(eq(7L), eq(TemplateStatus.DRAFT), eq(TemplateStatus.SUBMITTED), any()))
                .thenReturn(1);

        service.markAsSubmitted(t);

        verify(history).recordStatus(t, TemplateStatus.DRAFT, null);
    }

    @Test
    void metasAcceptanceRecordsStatusAndARecategorisation() {
        WhatsappTemplate t = template(TemplateStatus.SUBMITTED);
        t.setCategory(TemplateCategory.UTILITY);
        when(repo.findById(7L)).thenReturn(Optional.of(t));

        service.markAsAcceptedByMeta(t, "meta-1", "PENDING", "MARKETING", "{}");

        verify(history).recordStatusAndCategory(t, TemplateStatus.SUBMITTED, TemplateCategory.UTILITY, null);
        assertThat(t.getStatus()).isEqualTo(TemplateStatus.PENDING);
        assertThat(t.getCategory()).isEqualTo(TemplateCategory.MARKETING);
    }

    @Test
    void aFailedSubmissionRecordsSubmittedToFailed() {
        WhatsappTemplate t = template(TemplateStatus.SUBMITTED);
        when(repo.findById(7L)).thenReturn(Optional.of(t));

        service.markAsFailed(t, "Variables can't be at the start", null);

        verify(history).recordStatus(t, TemplateStatus.SUBMITTED, null);
        assertThat(t.getStatus()).isEqualTo(TemplateStatus.FAILED);
    }

    @Test
    void anOutcomeForARowNoLongerSubmittedRecordsNothing() {
        WhatsappTemplate t = template(TemplateStatus.APPROVED);
        when(repo.findById(7L)).thenReturn(Optional.of(t));

        service.markAsFailed(t, "late", null);

        verify(history, never()).recordStatus(any(), any(), any());
    }

    private static WhatsappTemplate template(TemplateStatus status) {
        WhatsappTemplate t = new WhatsappTemplate();
        t.setId(7L);
        t.setProjectId(101L);
        t.setStatus(status);
        return t;
    }
}
