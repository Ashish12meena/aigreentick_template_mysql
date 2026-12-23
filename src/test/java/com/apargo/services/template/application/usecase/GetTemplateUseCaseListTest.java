package com.apargo.services.template.application.usecase;

import com.apargo.services.template.application.dto.TenantScope;
import com.apargo.services.template.application.dto.query.TemplateListQuery;
import com.apargo.services.template.application.mapper.TemplateDetailResultMapper;
import com.apargo.services.template.application.mapper.TemplateResultMapper;
import com.apargo.services.template.application.port.out.WabaNumberDirectoryPort;
import com.apargo.services.template.common.error.ErrorCode;
import com.apargo.services.template.common.exception.ResourceNotFoundException;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.service.TemplateQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The template list: a number narrows to its WABA, resolved through waba-service before the query. */
class GetTemplateUseCaseListTest {

    private final TemplateQueryService queries = mock(TemplateQueryService.class);
    private final WabaNumberDirectoryPort numbers = mock(WabaNumberDirectoryPort.class);
    private final GetTemplateUseCaseImpl useCase = new GetTemplateUseCaseImpl(queries, new TemplateResultMapper(),
            mock(TemplateDetailResultMapper.class), numbers);

    private static TemplateListQuery query(Long wabaPhoneNumberId, Boolean needsInput) {
        return new TemplateListQuery(5L, 798L, TemplateStatus.APPROVED, null, "opt", wabaPhoneNumberId, needsInput,
                0, 100, "name", "asc");
    }

    @Test
    void aNumberIsResolvedToItsWabaAndBothFiltersReachTheQuery() {
        when(numbers.wabaIdOfNumber(12L, new TenantScope(5L, 798L))).thenReturn("WABA1");
        when(queries.listByProject(any(), any(), any(), any(), any(), any(), anyInt(), anyInt(), any(), any()))
                .thenReturn(Page.empty());

        useCase.list(query(12L, false));

        verify(queries).listByProject(798L, TemplateStatus.APPROVED, null, "opt", "WABA1", false, 0, 100, "name",
                "asc");
    }

    @Test
    void withoutANumberWabaServiceIsNotCalled() {
        when(queries.listByProject(any(), any(), any(), any(), any(), any(), anyInt(), anyInt(), any(), any()))
                .thenReturn(Page.empty());

        useCase.list(query(null, null));

        verifyNoInteractions(numbers);
        verify(queries).listByProject(798L, TemplateStatus.APPROVED, null, "opt", null, null, 0, 100, "name", "asc");
    }

    @Test
    void aNumberOfAnotherProjectStopsTheListBeforeTheQuery() {
        when(numbers.wabaIdOfNumber(anyLong(), any())).thenThrow(new ResourceNotFoundException(
                ErrorCode.PHONE_NUMBER_NOT_IN_PROJECT, "Business number 12 is not in this project"));

        assertThatThrownBy(() -> useCase.list(query(12L, null))).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(queries);
    }
}
