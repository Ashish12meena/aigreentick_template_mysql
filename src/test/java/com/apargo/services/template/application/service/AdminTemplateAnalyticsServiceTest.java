package com.apargo.services.template.application.service;

import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.AdminApprovalReport;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.OrganizationApprovals;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ApprovalCounts;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ReasonCount;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort.StatusChange;
import com.apargo.services.template.common.exception.InvalidRequestException;
import com.apargo.services.template.infrastructure.config.properties.AnalyticsProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminTemplateAnalyticsServiceTest {

    /** Noon UTC on 20 Dec. */
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private final AdminTemplateAnalyticsPort repository = mock(AdminTemplateAnalyticsPort.class);
    private final AnalyticsProperties properties = new AnalyticsProperties();

    @BeforeEach
    void defaults() {
        properties.getCountingSince().setTemplateHistory(LocalDate.parse("2026-12-01"));
        when(repository.statusChanges(any(), any(), any(), any())).thenReturn(List.of());
    }

    @Test
    void countsWithThePerProjectRulesPerDayAndAgainstThePreviousStretch() {
        // 7D in UTC: 14–20 Dec; previous 7–13 Dec. Read from 7 Dec 00:00 to 21 Dec 00:00.
        when(repository.statusChanges(isNull(), isNull(), eq(Instant.parse("2026-12-07T00:00:00Z")),
                eq(Instant.parse("2026-12-21T00:00:00Z")))).thenReturn(List.of(
                change(5L, "2026-12-10T10:00:00Z", "PENDING", "APPROVED", null),   // previous
                change(5L, "2026-12-15T09:00:00Z", "DRAFT", "SUBMITTED", null),
                change(5L, "2026-12-15T10:00:00Z", "SUBMITTED", "APPROVED", null),
                change(8L, "2026-12-15T11:00:00Z", "SUBMITTED", "REJECTED", "INVALID_FORMAT"),
                change(8L, "2026-12-16T08:00:00Z", "REJECTED", "PENDING", null),   // edit sent back: submitted
                change(8L, "2026-12-16T09:00:00Z", "PENDING", "APPROVED", null),
                change(8L, "2026-12-17T09:00:00Z", "SUBMITTED", "FAILED", null),
                change(8L, "2026-12-18T09:00:00Z", "APPROVED", "PAUSED", null)));

        AdminApprovalReport report = service().approvals("7D", null, null, null, null, null, "submitted", true, 0, 20);

        assertThat(report.from()).isEqualTo("2026-12-14");
        assertThat(report.totals()).isEqualTo(new ApprovalCounts(null, 2L, 2L, 1L, 1L, 1L, 0L, 66.7));
        assertThat(report.previous()).isEqualTo(new ApprovalCounts(null, 0L, 1L, 0L, 0L, 0L, 0L, 100.0));
        assertThat(report.series()).hasSize(7);
        assertThat(report.series().get(1))
                .isEqualTo(new ApprovalCounts(LocalDate.parse("2026-12-15"), 1L, 1L, 1L, 0L, 0L, 0L, 50.0));
        assertThat(report.series().get(0))
                .isEqualTo(new ApprovalCounts(LocalDate.parse("2026-12-14"), 0L, 0L, 0L, 0L, 0L, 0L, null));
        assertThat(report.topRejectionReasons()).containsExactly(new ReasonCount("INVALID_FORMAT", 1));
    }

    @Test
    void daysBeforeHistoryWasRecordedAreNullNotZero() {
        properties.getCountingSince().setTemplateHistory(LocalDate.parse("2026-12-16"));

        AdminApprovalReport report = service().approvals("7D", null, null, null, null, null, "submitted", true, 0, 20);

        assertThat(report.totals().submitted()).isNull();
        assertThat(report.previous().submitted()).isNull();
        assertThat(report.series()).extracting(ApprovalCounts::submitted)
                .containsExactly(null, null, 0L, 0L, 0L, 0L, 0L);
    }

    @Test
    void daysFollowTheTimezoneSent() {
        // 19 Dec 20:00 UTC is 20 Dec 01:30 in Kolkata.
        when(repository.statusChanges(any(), any(), any(), any())).thenReturn(List.of(
                change(5L, "2026-12-19T20:00:00Z", "DRAFT", "SUBMITTED", null)));

        AdminApprovalReport report = service().approvals("7D", null, null, "Asia/Kolkata", null, null, "submitted", true,
                0, 20);

        verify(repository).statusChanges(null, null, Instant.parse("2026-12-06T18:30:00Z"),
                Instant.parse("2026-12-20T18:30:00Z"));
        assertThat(report.timezone()).isEqualTo("Asia/Kolkata");
        assertThat(report.series().getLast().submitted()).isEqualTo(1L);
    }

    @Test
    void rejectionReasonsComeFromThePeriodMostFrequentFirst() {
        when(repository.statusChanges(any(), any(), any(), any())).thenReturn(List.of(
                change(5L, "2026-12-08T10:00:00Z", "SUBMITTED", "REJECTED", "OLD_REASON"),  // previous stretch
                change(5L, "2026-12-15T10:00:00Z", "SUBMITTED", "REJECTED", "TAG_CONTENT_MISMATCH"),
                change(8L, "2026-12-15T11:00:00Z", "SUBMITTED", "REJECTED", null),
                change(8L, "2026-12-16T11:00:00Z", "SUBMITTED", "REJECTED", "TAG_CONTENT_MISMATCH")));

        AdminApprovalReport report = service().approvals("7D", null, null, null, null, null, "submitted", true, 0, 20);

        assertThat(report.topRejectionReasons()).containsExactly(
                new ReasonCount("TAG_CONTENT_MISMATCH", 2), new ReasonCount("No reason given", 1));
    }

    @Test
    void ranksOrganizationsBySortThenIdAndLeavesUnknownOnesOutOfTheRanking() {
        when(repository.statusChanges(any(), any(), any(), any())).thenReturn(List.of(
                change(5L, "2026-12-15T09:00:00Z", "DRAFT", "SUBMITTED", null),
                change(5L, "2026-12-15T10:00:00Z", "SUBMITTED", "REJECTED", null),
                change(8L, "2026-12-15T09:00:00Z", "DRAFT", "SUBMITTED", null),
                change(8L, "2026-12-15T09:10:00Z", "DRAFT", "SUBMITTED", null),
                change(8L, "2026-12-16T09:00:00Z", "SUBMITTED", "APPROVED", null),
                change(9L, "2026-12-16T09:00:00Z", "DRAFT", "SUBMITTED", null),
                change(null, "2026-12-16T09:00:00Z", "DRAFT", "SUBMITTED", null)));  // template row gone

        AdminApprovalReport bySubmitted = service().approvals("7D", null, null, null, null, null, "submitted", true, 0, 20);
        AdminApprovalReport byRejected = service().approvals("7D", null, null, null, null, null, "rejected", true, 0, 20);
        AdminApprovalReport ascending = service().approvals("7D", null, null, null, null, null, "submitted", false, 0, 2);

        assertThat(bySubmitted.totals().submitted()).isEqualTo(5L);
        assertThat(bySubmitted.byOrganization().totalItems()).isEqualTo(3);
        assertThat(bySubmitted.byOrganization().items()).extracting(OrganizationApprovals::organizationId)
                .containsExactly(8L, 5L, 9L);
        assertThat(bySubmitted.byOrganization().items().getFirst())
                .isEqualTo(new OrganizationApprovals(8L, 2, 1, 0, 0, 0, 0, 100.0));
        assertThat(byRejected.byOrganization().items()).extracting(OrganizationApprovals::organizationId)
                .containsExactly(5L, 8L, 9L);
        assertThat(ascending.byOrganization().items()).extracting(OrganizationApprovals::organizationId)
                .containsExactly(5L, 9L);
    }

    @Test
    void aPagePastTheEndIsEmpty() {
        when(repository.statusChanges(any(), any(), any(), any())).thenReturn(List.of(
                change(5L, "2026-12-15T09:00:00Z", "DRAFT", "SUBMITTED", null)));

        AdminApprovalReport report = service().approvals("7D", null, null, null, null, null, "submitted", true, 3, 20);

        assertThat(report.byOrganization().items()).isEmpty();
        assertThat(report.byOrganization().totalItems()).isEqualTo(1);
    }

    @Test
    void theOrganizationAndProjectFiltersReachTheRead() {
        AdminApprovalReport report = service().approvals("30D", null, null, null, 5L, 798L, "submitted", true, 0, 20);

        verify(repository).statusChanges(eq(5L), eq(798L), any(), any());
        assertThat(report.organizationId()).isEqualTo(5L);
        assertThat(report.projectId()).isEqualTo(798L);
    }

    @Test
    void aBadPeriodIsRefused() {
        assertThatThrownBy(() -> service().approvals("5Y", null, null, null, null, null, "submitted", true, 0, 20))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("period");
    }

    private AdminTemplateAnalyticsService service() {
        return new AdminTemplateAnalyticsService(repository, properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static StatusChange change(Long org, String at, String before, String after, String reason) {
        return new StatusChange(org, Instant.parse(at), before, after, reason);
    }
}
