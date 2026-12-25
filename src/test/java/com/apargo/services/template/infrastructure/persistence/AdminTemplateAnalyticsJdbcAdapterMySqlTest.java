package com.apargo.services.template.infrastructure.persistence;

import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort.Rejection;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort.StatusChange;
import com.apargo.services.template.domain.model.TemplateStatusHistory;
import com.apargo.services.template.domain.repository.TemplateStatusHistoryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The system template view's SQL (doc 107, P4) on MySQL. Runs only when {@code template.mysql.url}
 * is set; never the live database (Hibernate creates and drops the schema):
 * {@code ./mvnw test -Dtest=AdminTemplateAnalyticsJdbcAdapterMySqlTest
 * -Dtemplate.mysql.url='jdbc:mysql://127.0.0.1:3407/templatechk_admin?createDatabaseIfNotExist=true'}.
 *
 * <p>Templates: 101 and 102 in organization 5, 201 in organization 8 (soft-deleted), 999 has no row.
 */
@DataJpaTest(properties = {
        "spring.config.import=",
        "spring.datasource.url=${template.mysql.url}",
        "spring.datasource.username=${template.mysql.user:root}",
        "spring.datasource.password=${template.mysql.password:}",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@EnabledIfSystemProperty(named = "template.mysql.url", matches = ".+")
@Import(AdminTemplateAnalyticsJdbcAdapter.class)
class AdminTemplateAnalyticsJdbcAdapterMySqlTest {

    private static final Instant FROM = Instant.parse("2026-12-14T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-21T00:00:00Z");

    @Autowired private AdminTemplateAnalyticsJdbcAdapter adapter;
    @Autowired private TemplateStatusHistoryRepository history;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void templates() {
        template(101, 5, 798, false);
        template(102, 5, 799, false);
        template(201, 8, 800, true);
    }

    @AfterEach
    void cleanUp() {
        history.deleteAll();
        jdbc.update("DELETE FROM whatsapp_templates");
    }

    @Test
    void readsStatusChangesOfThePeriodOldestFirstWithTheirOrganization() {
        save(101, "STATUS", "2026-12-14T00:00:00Z", "DRAFT", "SUBMITTED", null);           // at from: in
        save(102, "STATUS", "2026-12-15T10:00:00.123456Z", "SUBMITTED", "REJECTED", "INVALID_FORMAT");
        save(201, "STATUS", "2026-12-15T09:00:00Z", "SUBMITTED", "APPROVED", "ignored");   // soft-deleted
        save(999, "STATUS", "2026-12-16T09:00:00Z", "DRAFT", "SUBMITTED", null);           // row gone
        save(101, "QUALITY", "2026-12-16T10:00:00Z", "GREEN", "RED", null);                // not STATUS
        save(101, "STATUS", "2026-12-13T23:59:59.999999Z", "DRAFT", "SUBMITTED", null);    // before from
        save(101, "STATUS", "2026-12-21T00:00:00Z", "SUBMITTED", "APPROVED", null);        // at to: out

        List<StatusChange> all = adapter.statusChanges(ReportScope.system(null, null), FROM, TO);

        assertThat(all).containsExactly(
                new StatusChange(5L, 798L, Instant.parse("2026-12-14T00:00:00Z"), "DRAFT", "SUBMITTED", null),
                new StatusChange(8L, 798L, Instant.parse("2026-12-15T09:00:00Z"), "SUBMITTED", "APPROVED", null),
                new StatusChange(5L, 798L, Instant.parse("2026-12-15T10:00:00.123456Z"), "SUBMITTED", "REJECTED",
                        "INVALID_FORMAT"),
                new StatusChange(null, 798L, Instant.parse("2026-12-16T09:00:00Z"), "DRAFT", "SUBMITTED", null));
    }

    @Test
    void filtersByOrganization() {
        save(101, "STATUS", "2026-12-15T10:00:00Z", "DRAFT", "SUBMITTED", null);
        save(102, "STATUS", "2026-12-16T10:00:00Z", "DRAFT", "SUBMITTED", null);
        save(201, "STATUS", "2026-12-17T10:00:00Z", "DRAFT", "SUBMITTED", null);
        save(999, "STATUS", "2026-12-18T10:00:00Z", "DRAFT", "SUBMITTED", null);

        assertThat(adapter.statusChanges(ReportScope.system(5L, null), FROM, TO)).extracting(StatusChange::changedAt).containsExactly(
                Instant.parse("2026-12-15T10:00:00Z"), Instant.parse("2026-12-16T10:00:00Z"));
        assertThat(adapter.statusChanges(ReportScope.system(8L, null), FROM, TO)).hasSize(1);
        assertThat(adapter.statusChanges(ReportScope.system(77L, null), FROM, TO)).isEmpty();
    }

    @Test
    void filtersByProject() {
        save(101, "STATUS", "2026-12-15T10:00:00Z", "DRAFT", "SUBMITTED", null);          // project 798
        save(102, 799, "STATUS", "2026-12-16T10:00:00Z", "DRAFT", "SUBMITTED", null);
        save(201, 800, "STATUS", "2026-12-17T10:00:00Z", "DRAFT", "SUBMITTED", null);

        assertThat(adapter.statusChanges(ReportScope.system(null, 798L), FROM, TO)).extracting(StatusChange::changedAt)
                .containsExactly(Instant.parse("2026-12-15T10:00:00Z"));
        assertThat(adapter.statusChanges(ReportScope.system(5L, 799L), FROM, TO)).extracting(StatusChange::changedAt)
                .containsExactly(Instant.parse("2026-12-16T10:00:00Z"));
        assertThat(adapter.statusChanges(ReportScope.system(8L, 798L), FROM, TO)).as("a project of another organization").isEmpty();
    }

    @Test
    void onlyTheGivenOrganizationsAreRead() {
        template(301, 9, 900, false);
        save(101, "STATUS", "2026-12-15T10:00:00Z", "DRAFT", "SUBMITTED", null);
        save(201, 800, "STATUS", "2026-12-16T10:00:00Z", "DRAFT", "SUBMITTED", null);      // organization 8
        save(301, 900, "STATUS", "2026-12-17T10:00:00Z", "DRAFT", "SUBMITTED", null);
        save(999, "STATUS", "2026-12-18T10:00:00Z", "DRAFT", "SUBMITTED", null);           // row gone
        Set<Long> family = Set.of(5L, 9L);

        assertThat(adapter.statusChanges(ReportScope.within(family, null, null), FROM, TO))
                .extracting(StatusChange::projectId).containsExactly(798L, 900L);
        assertThat(adapter.statusChanges(ReportScope.within(family, 9L, null), FROM, TO)).hasSize(1);
        assertThat(adapter.statusChanges(ReportScope.within(family, 8L, null), FROM, TO)).isEmpty();
        assertThat(adapter.statusChanges(ReportScope.within(family, null, 800L), FROM, TO)).isEmpty();
    }

    @Test
    void rejectionsCarryTheirTemplateAndTheSubmissionBeforeThem() {
        save(101, "STATUS", "2026-12-10T08:00:00Z", "DRAFT", "SUBMITTED", null);            // before the period
        save(101, "STATUS", "2026-12-14T08:00:00Z", "SUBMITTED", "REJECTED", "INVALID_FORMAT: detail");
        save(101, "STATUS", "2026-12-15T08:00:00Z", "REJECTED", "PENDING", null);           // edited, sent back
        save(101, "STATUS", "2026-12-16T08:00:00.123456Z", "PENDING", "REJECTED", null);
        save(201, 800, "STATUS", "2026-12-17T08:00:00Z", "PENDING", "REJECTED", "TAG_CONTENT_MISMATCH");  // org 8
        save(999, "STATUS", "2026-12-18T08:00:00Z", "PENDING", "REJECTED", null);           // row gone
        save(102, "STATUS", "2026-12-18T09:00:00Z", "SUBMITTED", "APPROVED", null);
        save(102, "STATUS", "2026-12-21T00:00:00Z", "APPROVED", "REJECTED", null);          // at to: out

        assertThat(adapter.rejections(ReportScope.system(null, null), FROM, TO)).containsExactly(
                new Rejection(999, null, null, null, null, 798, null, null, Instant.parse("2026-12-18T08:00:00Z")),
                new Rejection(201, "t_201", "MARKETING", "en", 8L, 800, "TAG_CONTENT_MISMATCH", null,
                        Instant.parse("2026-12-17T08:00:00Z")),
                new Rejection(101, "t_101", "MARKETING", "en", 5L, 798, null, Instant.parse("2026-12-15T08:00:00Z"),
                        Instant.parse("2026-12-16T08:00:00.123456Z")),
                new Rejection(101, "t_101", "MARKETING", "en", 5L, 798, "INVALID_FORMAT: detail",
                        Instant.parse("2026-12-10T08:00:00Z"), Instant.parse("2026-12-14T08:00:00Z")));
        assertThat(adapter.rejections(ReportScope.within(Set.of(5L), null, null), FROM, TO)).hasSize(2);
        assertThat(adapter.rejections(ReportScope.within(Set.of(5L), 8L, null), FROM, TO)).isEmpty();
        assertThat(adapter.rejections(ReportScope.system(null, 800L), FROM, TO)).hasSize(1);
    }

    private void template(long id, long org, long project, boolean deleted) {
        jdbc.update("INSERT INTO whatsapp_templates (id, organization_id, project_id, waba_id, quality_rating, name, "
                        + "category, language, status, created_at, deleted_at) VALUES (?, ?, ?, 'waba-1', 'UNKNOWN', ?, "
                        + "'MARKETING', 'en', 'APPROVED', NOW(6), " + (deleted ? "NOW(6)" : "NULL") + ")",
                id, org, project, "t_" + id);
    }

    private void save(long template, String type, String at, String before, String after, String reason) {
        save(template, 798, type, at, before, after, reason);
    }

    private void save(long template, long project, String type, String at, String before, String after,
                      String reason) {
        history.saveAndFlush(TemplateStatusHistory.builder().templateId(template).projectId(project).changeType(type)
                .valueBefore(before).valueAfter(after).reason(reason).changedAt(Instant.parse(at)).build());
    }
}
