package com.apargo.services.template.application.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;

import com.apargo.services.template.application.audit.TemplateAuditEvents;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateQualityRating;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.TemplateStatusHistory;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.repository.TemplateStatusHistoryRepository;
import com.apargo.services.template.domain.service.TemplateCommandService;
import com.apargo.services.template.domain.service.TemplateHistoryRecorder;
import com.apargo.services.template.domain.service.TemplateQueryService;

/** Meta's three template webhooks each write history for a real change only (doc 98 task 1.2). */
class TemplateMetaEventHistoryTest {

    private final TemplateQueryService queryService = mock(TemplateQueryService.class);
    private final TemplateStatusHistoryRepository historyRepo = mock(TemplateStatusHistoryRepository.class);
    private final TemplateMetaEventService service = new TemplateMetaEventService(queryService,
            mock(TemplateCommandService.class), mock(TemplateAuditEvents.class),
            new TemplateHistoryRecorder(historyRepo), mock(TemplateMediaCopyService.class));

    private final WhatsappTemplate row = new WhatsappTemplate();

    TemplateMetaEventHistoryTest() {
        row.setId(7L);
        row.setProjectId(101L);
        row.setStatus(TemplateStatus.APPROVED);
        row.setCategory(TemplateCategory.UTILITY);
        row.setQualityRating(TemplateQualityRating.GREEN);
        when(queryService.findAllByMetaId("meta-1")).thenReturn(List.of(row));
    }

    @Test
    void aPauseWritesOneStatusRowWithMetasReason() {
        service.applyStatus("waba-1", "meta-1", "hello", "en", "PAUSED", "LOW_QUALITY", null);

        TemplateStatusHistory saved = onlySaved();
        assertThat(saved.getChangeType()).isEqualTo("STATUS");
        assertThat(saved.getValueBefore()).isEqualTo("APPROVED");
        assertThat(saved.getValueAfter()).isEqualTo("PAUSED");
        assertThat(saved.getReason()).isEqualTo("LOW_QUALITY");
    }

    @Test
    void aRejectionKeepsReasonAndDetail() {
        row.setStatus(TemplateStatus.PENDING);

        service.applyStatus("waba-1", "meta-1", "hello", "en", "REJECTED", "INVALID_FORMAT", "Bad header");

        assertThat(onlySaved().getReason()).isEqualTo("INVALID_FORMAT: Bad header");
    }

    @Test
    void aRedeliveredStatusWebhookWritesNothing() {
        service.applyStatus("waba-1", "meta-1", "hello", "en", "APPROVED", "NONE", null);

        verify(historyRepo, never()).save(any());
    }

    @Test
    void aQualityDropWritesAQualityRow() {
        service.applyQuality("meta-1", "RED");

        TemplateStatusHistory saved = onlySaved();
        assertThat(saved.getChangeType()).isEqualTo("QUALITY");
        assertThat(saved.getValueBefore()).isEqualTo("GREEN");
        assertThat(saved.getValueAfter()).isEqualTo("RED");
    }

    @Test
    void aRepeatedQualityWritesNothing() {
        service.applyQuality("meta-1", "GREEN");

        verify(historyRepo, never()).save(any());
    }

    @Test
    void aRecategorisationWritesACategoryRow() {
        service.applyCategory("meta-1", "MARKETING");

        TemplateStatusHistory saved = onlySaved();
        assertThat(saved.getChangeType()).isEqualTo("CATEGORY");
        assertThat(saved.getValueBefore()).isEqualTo("UTILITY");
        assertThat(saved.getValueAfter()).isEqualTo("MARKETING");
    }

    private TemplateStatusHistory onlySaved() {
        ArgumentCaptor<TemplateStatusHistory> captor = ArgumentCaptor.forClass(TemplateStatusHistory.class);
        verify(historyRepo).save(captor.capture());
        return captor.getValue();
    }
}
