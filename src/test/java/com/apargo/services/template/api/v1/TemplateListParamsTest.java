package com.apargo.services.template.api.v1;

import com.apargo.services.template.api.mapper.CreateTemplateApiMapper;
import com.apargo.services.template.api.mapper.TemplateDetailResponseMapper;
import com.apargo.services.template.api.mapper.TemplateResponseMapper;
import com.apargo.services.template.application.dto.query.TemplateListQuery;
import com.apargo.services.template.application.dto.result.TemplateSummaryResult;
import com.apargo.services.template.application.port.in.CreateTemplateUseCase;
import com.apargo.services.template.application.port.in.DeleteTemplateUseCase;
import com.apargo.services.template.application.port.in.EditTemplateUseCase;
import com.apargo.services.template.application.port.in.GetTemplateUseCase;
import com.apargo.services.template.application.port.in.SubmitDraftToMetaUseCase;
import com.apargo.services.template.application.port.in.SyncTemplateFromFacebookUseCase;
import com.apargo.services.template.application.port.in.UpdateDraftTemplateUseCase;
import com.apargo.services.template.application.port.in.WhatsappTemplateMediaUseCase;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code GET /api/v1/templates/my-templates}: the picker filters reach the use case, the row flags come back. */
class TemplateListParamsTest {

    private final GetTemplateUseCase templates = mock(GetTemplateUseCase.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new TemplateController(
            mock(CreateTemplateUseCase.class), templates, mock(UpdateDraftTemplateUseCase.class),
            mock(SubmitDraftToMetaUseCase.class), mock(DeleteTemplateUseCase.class), mock(EditTemplateUseCase.class),
            mock(SyncTemplateFromFacebookUseCase.class), mock(WhatsappTemplateMediaUseCase.class),
            mock(CreateTemplateApiMapper.class), mock(TemplateDetailResponseMapper.class),
            new TemplateResponseMapper())).build();

    @Test
    void wabaPhoneNumberIdAndNeedsInputReachTheUseCaseAndEachRowCarriesTheFlags() throws Exception {
        TemplateSummaryResult row = TemplateSummaryResult.builder().id(91L).name("optout_ok")
                .status(TemplateStatus.APPROVED).category(TemplateCategory.UTILITY).language("en")
                .hasVariables(false).needsInput(false).build();
        when(templates.list(any())).thenReturn(new PageImpl<>(List.of(row), PageRequest.of(0, 100), 1));

        mvc.perform(get("/api/v1/templates/my-templates")
                        .header("X-Org-Id", "5").header("X-Project-Id", "798")
                        .param("status", "APPROVED").param("needsInput", "false").param("wabaPhoneNumberId", "12")
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value(91))
                .andExpect(jsonPath("$.data.items[0].hasVariables").value(false))
                .andExpect(jsonPath("$.data.items[0].needsInput").value(false));

        ArgumentCaptor<TemplateListQuery> query = ArgumentCaptor.forClass(TemplateListQuery.class);
        verify(templates).list(query.capture());
        assertThat(query.getValue()).isEqualTo(new TemplateListQuery(5L, 798L, TemplateStatus.APPROVED, null, null,
                12L, false, 0, 100, "createdAt", "desc"));
    }

    @Test
    void withoutTheNewParametersTheListIsUnfiltered() throws Exception {
        when(templates.list(any())).thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        mvc.perform(get("/api/v1/templates/my-templates").header("X-Org-Id", "5").header("X-Project-Id", "798"))
                .andExpect(status().isOk());

        ArgumentCaptor<TemplateListQuery> query = ArgumentCaptor.forClass(TemplateListQuery.class);
        verify(templates).list(query.capture());
        assertThat(query.getValue().wabaPhoneNumberId()).isNull();
        assertThat(query.getValue().needsInput()).isNull();
    }
}
