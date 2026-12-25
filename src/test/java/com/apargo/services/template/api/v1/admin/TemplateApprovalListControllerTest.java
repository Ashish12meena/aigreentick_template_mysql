package com.apargo.services.template.api.v1.admin;

import com.apargo.services.template.api.advice.GlobalExceptionHandler;
import com.apargo.services.template.application.audit.TemplateAuditEvents;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.ApprovalFilter;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.Ranking;
import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.RejectedTemplate;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.RejectionPage;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.RejectionQuery;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.ReportFile;
import com.apargo.services.template.domain.enums.TemplateCategory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The issue 141 endpoints over HTTP: parameters, organizations and files. */
class TemplateApprovalListControllerTest {

    private static final String SYSTEM = "/api/v1/system/analytics/template-approvals";
    private static final String ORG = "/api/v1/org/analytics/template-approvals";
    private static final ReportFile FILE = new ReportFile("a.csv", "text/csv;charset=UTF-8",
            out -> out.write("x,y".getBytes(StandardCharsets.UTF_8)));

    private final TemplateApprovalListUseCase lists = mock(TemplateApprovalListUseCase.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new TemplateApprovalListController(lists))
            .setControllerAdvice(new GlobalExceptionHandler(mock(TemplateAuditEvents.class))).build();

    @Test
    void theRejectionsListTakesEveryFilter() throws Exception {
        when(lists.rejections(any(), eq(0), eq(20))).thenReturn(new RejectionPage(List.of(new RejectedTemplate(7,
                "diwali", "MARKETING", "en", 5L, 798, "INVALID_FORMAT", "why", null, null)), 0, 20, 21));

        mvc.perform(get(ORG + "/rejections").header("X-Org-Id", "5").header("X-Org-Ids", "5,9")
                        .param("reason", "INVALID_FORMAT").param("category", "MARKETING,UTILITY")
                        .param("search", "diwali").param("sort", "templateName").param("order", "asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].reasonDetail").value("why"))
                .andExpect(jsonPath("$.data.pagination.totalPages").value(2));

        ArgumentCaptor<RejectionQuery> asked = ArgumentCaptor.forClass(RejectionQuery.class);
        verify(lists).rejections(asked.capture(), anyInt(), anyInt());
        assertThat(asked.getValue().scope()).isEqualTo(ReportScope.within(Set.of(5L, 9L), null, null));
        assertThat(asked.getValue().categories())
                .containsExactly(TemplateCategory.MARKETING, TemplateCategory.UTILITY);
        assertThat(asked.getValue().descending()).isFalse();
    }

    @Test
    void theApprovalsFileTakesTheReportsFiltersAndAnEmptySortIsTheDefault() throws Exception {
        when(lists.exportApprovals(any(), any(), any(), any(), any(), any(), any(), eq(true), any(), any()))
                .thenReturn(FILE);

        mvc.perform(get(SYSTEM + "/export").param("groupBy", "project").param("sort", "").param("hasRejected", "true")
                        .param("maxApprovalRate", "80").param("format", "XLSX"))
                .andExpect(status().isOk()).andExpect(content().string("x,y"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"a.csv\""));

        verify(lists).exportApprovals(null, null, null, null, ReportScope.system(null, null), Ranking.PROJECT, null,
                true, new ApprovalFilter(true, null, null, 80.0), "XLSX");
    }

    @Test
    void withoutAnOrganizationTheRequestIsRefused() throws Exception {
        for (String path : List.of("/rejections", "/rejections/export", "/export")) {
            mvc.perform(get(ORG + path)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(lists);
    }

    @ParameterizedTest
    @CsvSource({"/export,sort,name", "/export,groupBy,day", "/export,minApprovalRate,101", "/export,hasFailed,maybe",
            "/rejections,category,OTHER", "/rejections,order,up", "/rejections/export,from,yesterday"})
    void aBadValueIsA422(String path, String name, String value) throws Exception {
        mvc.perform(get(SYSTEM + path).param(name, value)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value(name));
        verifyNoInteractions(lists);
    }

    @Test
    void aReversedRateRangeIsA422() throws Exception {
        mvc.perform(get(SYSTEM + "/export").param("minApprovalRate", "80").param("maxApprovalRate", "20"))
                .andExpect(status().isUnprocessableEntity());
        verifyNoInteractions(lists);
    }
}
