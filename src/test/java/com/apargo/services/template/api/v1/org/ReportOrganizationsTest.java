package com.apargo.services.template.api.v1.org;

import com.apargo.services.template.common.error.ErrorCode;
import com.apargo.services.template.common.exception.InvalidHeaderException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Which organizations an organization report covers (doc 109 §7). */
class ReportOrganizationsTest {

    @Test
    void theListReplacesTheOrganizationHeader() {
        assertThat(ReportOrganizations.from(5L, null)).containsExactly(5L);
        assertThat(ReportOrganizations.from(5L, "9, 12")).containsExactly(9L, 12L);
        assertThat(ReportOrganizations.from(null, "9,9")).containsExactly(9L);
    }

    @Test
    void withoutAnyOrganizationTheRequestIsRefused() {
        assertThatThrownBy(() -> ReportOrganizations.from(null, " "))
                .isInstanceOfSatisfying(InvalidHeaderException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.BAD_REQUEST))
                .hasMessage("Missing required header 'X-Org-Id'");
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "5,", ",", "5,-9", "0", "5;9"})
    void aMalformedListIsRefusedAndNeverFallsBack(String ids) {
        assertThatThrownBy(() -> ReportOrganizations.from(5L, ids)).isInstanceOf(InvalidHeaderException.class);
    }
}
