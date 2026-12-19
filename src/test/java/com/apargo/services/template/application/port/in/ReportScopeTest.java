package com.apargo.services.template.application.port.in;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Whose figures a report covers (doc 109 §6.3). */
class ReportScopeTest {

    @Test
    void theSystemSeesEveryOrganizationOrTheOneAskedFor() {
        assertThat(ReportScope.system(null, null).organizationIds()).isNull();
        assertThat(ReportScope.system(6L, null).organizationIds()).containsExactly(6L);
    }

    @Test
    void aFilterNarrowsTheAllowedOrganizationsAndNeverAddsOne() {
        Set<Long> allowed = Set.of(5L, 9L);

        assertThat(ReportScope.within(allowed, null, 798L).organizationIds()).containsExactlyInAnyOrder(5L, 9L);
        assertThat(ReportScope.within(allowed, 9L, null).organizationIds()).containsExactly(9L);
        assertThat(ReportScope.within(allowed, 6L, null).organizationIds()).isEmpty();
    }

    @Test
    void anOrganizationReportNeverMeansEveryOrganization() {
        assertThatThrownBy(() -> ReportScope.within(Set.of(), null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReportScope.within(null, null, null)).isInstanceOf(IllegalArgumentException.class);
    }
}
