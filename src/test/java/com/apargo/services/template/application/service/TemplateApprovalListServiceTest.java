package com.apargo.services.template.application.service;

import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.ApprovalFilter;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.OrganizationApprovals;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.ProjectApprovals;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.Ranking;
import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.RejectedTemplate;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.RejectionQuery;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.ReportFile;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort.Rejection;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort.StatusChange;
import com.apargo.services.template.common.exception.InvalidRequestException;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.infrastructure.config.properties.AnalyticsProperties;
import com.apargo.services.template.infrastructure.file.SpreadsheetWriterAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The rejection list, and the ranking's filters, sorts and file (issue 141). */
class TemplateApprovalListServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC);
    private static final ReportScope ALL = ReportScope.system(null, null);

    private final AdminTemplateAnalyticsPort repository = mock(AdminTemplateAnalyticsPort.class);
    private AdminTemplateAnalyticsService report;
    private TemplateApprovalListService service;

    @BeforeEach
    void setUp() {
        AnalyticsProperties properties = new AnalyticsProperties();
        properties.getCountingSince().setTemplateHistory(LocalDate.parse("2026-12-01"));
        report = new AdminTemplateAnalyticsService(repository, properties, CLOCK);
        service = new TemplateApprovalListService(repository, report, new SpreadsheetWriterAdapter(), CLOCK);
        when(repository.rejections(any(), any(), any())).thenReturn(List.of(            // newest first
                new Rejection(4, null, null, null, null, 799, " ", null, at(19)),
                new Rejection(3, "Beta_offer", "UTILITY", "hi", 5L, 798, "INVALID_FORMAT", at(12), at(18)),
                new Rejection(2, "alpha", "MARKETING", "en", 5L, 798,
                        "INVALID_FORMAT: Remove the link, then resend", at(16), at(17)),
                new Rejection(1, "gamma", "MARKETING", "en", 5L, 799, "Too many words: shorten", at(13), at(15))));
    }

    private static Instant at(int day) {
        return Instant.parse("2026-12-%02dT20:00:00Z".formatted(day));
    }

    private static RejectionQuery query(String reason, List<TemplateCategory> category, String search, String sort,
                                        boolean descending) {
        return new RejectionQuery(ALL, "7D", null, null, null, reason, category, search, sort, descending);
    }

    private List<Long> ids(RejectionQuery query) {
        return service.rejections(query, 0, 100).items().stream().map(RejectedTemplate::templateId).toList();
    }

    private static List<String> lines(ReportFile file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        file.body().writeTo(out);
        return out.toString(StandardCharsets.UTF_8).replace("\uFEFF", "").lines().toList();
    }

    @Test
    void theReasonIsMetasCodeAndTheDetailIsApart() {
        List<RejectedTemplate> all = service.rejections(query(null, null, null, null, true), 0, 10).items();

        assertThat(all.get(2).reason()).isEqualTo("INVALID_FORMAT");
        assertThat(all.get(2).reasonDetail()).isEqualTo("Remove the link, then resend");
        assertThat(all.get(1).reasonDetail()).isNull();
        assertThat(all.get(3).reason()).as("no code: the text as a whole").isEqualTo("Too many words: shorten");
        assertThat(all.get(0).reason()).isEqualTo("No reason given");
    }

    @Test
    void aReasonOfTheReportListsAsManyRowsAsItsCount() {
        when(repository.statusChanges(any(), any(), any())).thenReturn(List.of(
                rejected("INVALID_FORMAT"), rejected("INVALID_FORMAT: Remove the link, then resend"),
                rejected("Too many words: shorten"), rejected(null)));

        report.approvals("7D", null, null, null, ALL, Ranking.ORGANIZATION, null, true, 0, 20).topRejectionReasons()
                .forEach(r -> assertThat(ids(query(r.reason(), null, null, null, true))).as(r.reason())
                        .hasSize((int) r.count()));
    }

    private static StatusChange rejected(String reason) {
        return new StatusChange(5L, 798, at(17), "PENDING", "REJECTED", reason);
    }

    @Test
    void filtersSearchSortsAndPages() {
        assertThat(ids(query(null, null, null, null, true))).containsExactly(4L, 3L, 2L, 1L);
        assertThat(ids(query(null, null, null, "rejectedAt", false))).containsExactly(1L, 2L, 3L, 4L);
        assertThat(ids(query(null, null, null, "submittedAt", false))).containsExactly(3L, 1L, 2L, 4L);
        assertThat(ids(query(null, null, null, "templateName", true))).last().isEqualTo(4L);
        assertThat(ids(query(null, List.of(TemplateCategory.MARKETING), null, null, true))).containsExactly(2L, 1L);
        assertThat(ids(query(null, null, " BETA", null, true))).containsExactly(3L);
        assertThat(service.rejections(query(null, null, null, null, true), 1, 3).items()).hasSize(1);
        assertThat(service.rejections(query(null, null, null, null, true), 1, 3).totalItems()).isEqualTo(4);
        assertThatThrownBy(() -> ids(query(null, null, null, "name", true)))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("rejectedAt");
    }

    @Test
    void daysAreCutInTheAskedZone() {
        service.rejections(new RejectionQuery(ALL, "TODAY", null, null, "Asia/Kolkata", null, null, null, null, true),
                0, 20);
        verify(repository).rejections(ALL, Instant.parse("2026-12-19T18:30:00Z"),
                Instant.parse("2026-12-20T18:30:00Z"));
    }

    @Test
    void theRejectionsFileHasEveryRowAndLocalTimes() throws IOException {
        ReportFile file = service.exportRejections(new RejectionQuery(ALL, "7D", null, null, "Asia/Kolkata", null,
                null, null, null, true), "csv");

        assertThat(file.fileName()).isEqualTo("template-rejections-2026-12-14-to-2026-12-20.csv");
        assertThat(lines(file)).hasSize(5).element(3).isEqualTo("2,alpha,MARKETING,en,5,798,INVALID_FORMAT,"
                + "\"Remove the link, then resend\",2026-12-17 01:30:00,2026-12-18 01:30:00");
        assertThatThrownBy(() -> service.exportRejections(query(null, null, null, null, true), "PDF"))
                .isInstanceOf(InvalidRequestException.class);
    }

    // ── the ranking ─────────────────────────────────────────────────────────

    private void activity() {
        when(repository.statusChanges(any(), any(), any())).thenReturn(List.of(
                change(5, 798, "SUBMITTED", "APPROVED"), change(5, 798, "SUBMITTED", "APPROVED"),
                change(5, 798, "SUBMITTED", "REJECTED"),                                        // 66.7
                change(5, 799, "SUBMITTED", "APPROVED"), change(5, 799, "APPROVED", "PAUSED"),  // 100
                change(8, 800, "SUBMITTED", "FAILED"), change(8, 800, "DRAFT", "SUBMITTED")));  // no rate
    }

    private static StatusChange change(long org, long project, String before, String after) {
        return new StatusChange(org, project, at(17), before, after, null);
    }

    private List<Long> projects(String sort, boolean descending, ApprovalFilter filter) {
        return report.approvals("7D", null, null, null, ALL, Ranking.PROJECT, sort, descending, 0, 20, filter)
                .byProject().items().stream().map(ProjectApprovals::projectId).toList();
    }

    @Test
    void theRankingSortsByEveryFigureAndARowWithoutARateIsLastEitherWay() {
        activity();
        assertThat(projects("approvalRate", true, ApprovalFilter.NONE)).containsExactly(799L, 798L, 800L);
        assertThat(projects("approvalRate", false, ApprovalFilter.NONE)).containsExactly(798L, 799L, 800L);
        assertThat(projects("failed", true, ApprovalFilter.NONE)).first().isEqualTo(800L);
        assertThat(projects("paused", true, ApprovalFilter.NONE)).first().isEqualTo(799L);
    }

    @Test
    void filtersChooseTheRowsAndLeaveTheTotalsAlone() {
        activity();
        assertThat(projects(null, true, new ApprovalFilter(true, null, null, null))).containsExactly(798L);
        assertThat(projects(null, true, new ApprovalFilter(false, true, null, null))).containsExactly(800L);
        assertThat(projects(null, true, new ApprovalFilter(null, null, 66.7, null))).containsExactly(798L, 799L);
        assertThat(projects(null, true, new ApprovalFilter(null, null, null, 99.0))).containsExactly(798L);

        var filtered = report.approvals("7D", null, null, null, ALL, Ranking.PROJECT, null, true, 0, 20,
                new ApprovalFilter(true, null, null, null));
        assertThat(filtered.byProject().totalItems()).isEqualTo(1);
        assertThat(filtered.totals().approved()).isEqualTo(3);
    }

    @Test
    void theApprovalsFileHasTheListsRowsAndAnEmptyCellWithoutARate() throws IOException {
        activity();
        ReportFile file = service.exportApprovals("7D", null, null, null, ALL, Ranking.PROJECT, "approvalRate", true,
                ApprovalFilter.NONE, null);

        assertThat(file.fileName()).isEqualTo("template-approvals-by-project-2026-12-14-to-2026-12-20.csv");
        assertThat(lines(file)).containsExactly(
                "Organization ID,Project ID,Submitted,Approved,Rejected,Failed,Paused,Disabled,Approval rate %",
                "5,799,0,1,0,0,1,0,100.0", "5,798,0,2,1,0,0,0,66.7", "8,800,1,0,0,1,0,0,");
        assertThat(lines(service.exportApprovals("7D", null, null, null, ALL, Ranking.ORGANIZATION, null, true,
                ApprovalFilter.NONE, "CSV"))).hasSize(3).first().asString().startsWith("Organization ID,Submitted");
        assertThat(report.approvals("7D", null, null, null, ALL, Ranking.ORGANIZATION, null, true, 0, 20)
                .byOrganization().items()).extracting(OrganizationApprovals::organizationId).containsExactly(8L, 5L);
    }
}
