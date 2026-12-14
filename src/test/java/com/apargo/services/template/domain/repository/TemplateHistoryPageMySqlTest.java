package com.apargo.services.template.domain.repository;

import com.apargo.services.template.domain.model.TemplateStatusHistory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code findHistoryPage} on MySQL (doc 98 task 3.3): the JPQL parses, microsecond times survive
 * the round trip, the cursor tie-break on id works and the far-date open ends bind.
 *
 * <p>Runs only when {@code template.mysql.url} is set; never the live database (Hibernate creates
 * and drops the schema). See {@code UpdateDraftTemplateMySqlTest} for the command.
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
class TemplateHistoryPageMySqlTest {

    private static final Instant EARLIEST = Instant.parse("1970-01-02T00:00:00Z");
    private static final Instant LATEST = Instant.parse("9000-01-01T00:00:00Z");
    private static final Set<String> ALL = Set.of("STATUS", "QUALITY", "CATEGORY");

    @Autowired private TemplateStatusHistoryRepository repository;

    @AfterEach
    void cleanUp() {
        repository.deleteAll();
    }

    @Test
    void walksNewestFirstAcrossATieToTheMicrosecond() {
        Instant tie = Instant.parse("2026-12-15T10:00:00.123456Z");
        long a = save(11, "STATUS", tie);
        long b = save(11, "QUALITY", tie);
        long c = save(11, "STATUS", Instant.parse("2026-12-15T10:00:00.123457Z"));
        save(12, "STATUS", Instant.parse("2026-12-16T00:00:00Z"));

        List<TemplateStatusHistory> first = repository.findHistoryPage(11L, ALL, EARLIEST, LATEST,
                LATEST, Long.MAX_VALUE, PageRequest.of(0, 2));
        assertThat(first).extracting(TemplateStatusHistory::getId).containsExactly(c, b);
        assertThat(first.get(1).getChangedAt()).isEqualTo(tie);

        List<TemplateStatusHistory> second = repository.findHistoryPage(11L, ALL, EARLIEST, LATEST,
                first.get(1).getChangedAt(), first.get(1).getId(), PageRequest.of(0, 2));
        assertThat(second).extracting(TemplateStatusHistory::getId).containsExactly(a);

        List<TemplateStatusHistory> statusOnly = repository.findHistoryPage(11L, Set.of("STATUS"),
                Instant.parse("2026-12-15T00:00:00Z"), Instant.parse("2026-12-16T00:00:00Z"),
                LATEST, Long.MAX_VALUE, PageRequest.of(0, 10));
        assertThat(statusOnly).extracting(TemplateStatusHistory::getId).containsExactly(c, a);
    }

    private long save(long template, String type, Instant at) {
        return repository.saveAndFlush(TemplateStatusHistory.builder().templateId(template).projectId(798L)
                .changeType(type).valueBefore("PENDING").valueAfter("APPROVED").changedAt(at).build()).getId();
    }
}
