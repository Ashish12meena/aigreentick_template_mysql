package com.apargo.services.template.application.service;

import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ApprovalCounts;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ApprovalReport;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ReasonCount;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.TemplateChange;
import com.apargo.services.template.common.exception.InvalidRequestException;
import com.apargo.services.template.domain.model.TemplateStatusHistory;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.repository.TemplateStatusHistoryRepository;
import com.apargo.services.template.domain.repository.WhatsappTemplateQueryRepository;
import com.apargo.services.template.infrastructure.config.properties.AnalyticsProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TemplateApprovalAnalyticsServiceTest {

    private static final long PROJECT = 798L;
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private final TemplateStatusHistoryRepository history = mock(TemplateStatusHistoryRepository.class);
    private final WhatsappTemplateQueryRepository templates = mock(WhatsappTemplateQueryRepository.class);
    private final AnalyticsProperties properties = new AnalyticsProperties();

    @BeforeEach
    void countingFromTheFirst() {
        properties.getCountingSince().setTemplateHistory(LocalDate.parse("2026-12-01"));
        WhatsappTemplate welcome = new WhatsappTemplate();
        ReflectionTestUtils.setField(welcome, "id", 11L);
        ReflectionTestUtils.setField(welcome, "name", "welcome");
        ReflectionTestUtils.setField(welcome, "language", "en");
        when(templates.findAllById(anyList())).thenReturn(List.of(welcome));
    }

    @Test
    void submissionsDecisionsReasonsAndChangesInThePeriod() {
        when(history.findByProjectIdAndChangedAtGreaterThanEqualAndChangedAtLessThanOrderByChangedAtAscIdAsc(
                eq(PROJECT), any(), any())).thenReturn(List.of(
                status(10, "2026-12-10T09:00:00Z", "DRAFT", "SUBMITTED", null),          // previous stretch
                status(10, "2026-12-10T10:00:00Z", "SUBMITTED", "APPROVED", null),       // previous stretch
                status(11, "2026-12-15T09:00:00Z", "DRAFT", "SUBMITTED", null),
                status(11, "2026-12-15T10:00:00Z", "SUBMITTED", "REJECTED", "INVALID_FORMAT"),
                status(11, "2026-12-16T09:00:00Z", "REJECTED", "PENDING", null),         // edit back to review
                status(11, "2026-12-16T10:00:00Z", "PENDING", "APPROVED", null),
                status(12, "2026-12-17T09:00:00Z", "DRAFT", "SUBMITTED", null),
                status(12, "2026-12-17T09:05:00Z", "SUBMITTED", "FAILED", "Meta refused"),
                status(13, "2026-12-18T09:00:00Z", "PENDING", "REJECTED", "INVALID_FORMAT"),
                status(14, "2026-12-18T09:30:00Z", "PENDING", "REJECTED", null),
                status(10, "2026-12-19T09:00:00Z", "APPROVED", "PAUSED", "Low quality"),
                row(11, "2026-12-19T10:00:00Z", "QUALITY", "GREEN", "YELLOW", null),
                row(11, "2026-12-19T11:00:00Z", "CATEGORY", "UTILITY", "MARKETING", null)));

        ApprovalReport report = service().approvals(PROJECT, "7D", null, null, null);

        assertThat(report.timezone()).isEqualTo("UTC");
        assertThat(report.from()).isEqualTo(LocalDate.parse("2026-12-14"));
        assertThat(report.totals()).isEqualTo(new ApprovalCounts(null, 3L, 1L, 3L, 1L, 1L, 0L, 25.0));
        assertThat(report.previous()).isEqualTo(new ApprovalCounts(null, 1L, 1L, 0L, 0L, 0L, 0L, 100.0));
        assertThat(report.series().get(1)).as("15 Dec").isEqualTo(
                new ApprovalCounts(LocalDate.parse("2026-12-15"), 1L, 0L, 1L, 0L, 0L, 0L, 0.0));
        assertThat(report.series().get(0).submitted()).isZero();
        assertThat(report.rejectionReasons()).containsExactly(
                new ReasonCount("INVALID_FORMAT", 2), new ReasonCount("No reason given", 1));
        assertThat(report.qualityChanges()).containsExactly(new TemplateChange(
                Instant.parse("2026-12-19T10:00:00Z"), 11, "welcome", "en", "QUALITY", "GREEN", "YELLOW"));
        assertThat(report.categoryChanges()).extracting(TemplateChange::valueAfter).containsExactly("MARKETING");
        verify(history).findByProjectIdAndChangedAtGreaterThanEqualAndChangedAtLessThanOrderByChangedAtAscIdAsc(
                PROJECT, Instant.parse("2026-12-07T00:00:00Z"), Instant.parse("2026-12-21T00:00:00Z"));
    }

    @Test
    void daysBeforeHistoryStartedAreNull() {
        properties.getCountingSince().setTemplateHistory(LocalDate.parse("2026-12-18"));
        when(history.findByProjectIdAndChangedAtGreaterThanEqualAndChangedAtLessThanOrderByChangedAtAscIdAsc(
                eq(PROJECT), any(), any())).thenReturn(List.of());

        ApprovalReport report = service().approvals(PROJECT, "7D", null, null, "Asia/Kolkata");

        assertThat(report.timezone()).isEqualTo("Asia/Kolkata");
        assertThat(report.totals().submitted()).isNull();
        assertThat(report.previous().approved()).isNull();
        assertThat(report.series()).extracting(ApprovalCounts::submitted)
                .containsExactly(null, null, null, null, 0L, 0L, 0L);
        assertThat(report.totals().approvalRate()).isNull();
    }

    @Test
    void anEditFromDraftIsNotASubmissionButFromApprovedItIs() {
        assertThat(TemplateApprovalAnalyticsService.isSubmission(status(1, "2026-12-15T00:00:00Z", "APPROVED", "PENDING", null))).isTrue();
        assertThat(TemplateApprovalAnalyticsService.isSubmission(status(1, "2026-12-15T00:00:00Z", "SUBMITTED", "PENDING", null))).isFalse();
        assertThat(TemplateApprovalAnalyticsService.isSubmission(status(1, "2026-12-15T00:00:00Z", null, "SUBMITTED", null))).isTrue();
    }

    @Test
    void badPeriodDatesOrZoneAreRefused() {
        assertThatThrownBy(() -> service().approvals(PROJECT, "2W", null, null, null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("period");
        assertThatThrownBy(() -> service().approvals(PROJECT, null, LocalDate.parse("2026-12-20"), null, null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("to is required");
        assertThatThrownBy(() -> service().approvals(PROJECT, null, null, null, "Nowhere/City"))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("timezone");
    }

    private TemplateApprovalAnalyticsService service() {
        return new TemplateApprovalAnalyticsService(history, templates, properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static TemplateStatusHistory status(long templateId, String at, String before, String after, String reason) {
        return row(templateId, at, "STATUS", before, after, reason);
    }

    private static TemplateStatusHistory row(long templateId, String at, String type, String before, String after,
                                             String reason) {
        return TemplateStatusHistory.builder()
                .templateId(templateId)
                .projectId(PROJECT)
                .changeType(type)
                .valueBefore(before)
                .valueAfter(after)
                .reason(reason)
                .changedAt(Instant.parse(at))
                .build();
    }
}
