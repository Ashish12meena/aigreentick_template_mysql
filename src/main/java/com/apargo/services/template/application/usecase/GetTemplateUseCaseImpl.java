package com.apargo.services.template.application.usecase;

import com.apargo.services.template.application.port.in.GetTemplateUseCase;

import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.apargo.services.template.application.dto.TenantScope;
import com.apargo.services.template.application.dto.query.TemplateListQuery;
import com.apargo.services.template.application.dto.result.TemplateDetailResult;
import com.apargo.services.template.application.dto.result.TemplateSummaryResult;
import com.apargo.services.template.application.mapper.TemplateDetailResultMapper;
import com.apargo.services.template.application.mapper.TemplateResultMapper;
import com.apargo.services.template.application.port.out.WabaNumberDirectoryPort;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.service.TemplateQueryService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GetTemplateUseCaseImpl implements GetTemplateUseCase {

    private final TemplateQueryService queryService;
    private final TemplateResultMapper resultMapper;
    private final TemplateDetailResultMapper detailResultMapper;
    private final WabaNumberDirectoryPort wabaNumbers;

    public TemplateDetailResult getById(Long templateId, Long projectId) {
        log.info("Fetching template id={} projectId={}", templateId, projectId);
        WhatsappTemplate template = queryService.getByIdAndProject(templateId, projectId);
        // Mapped here, inside the still-open transaction, so every lazy
        // collection on the entity graph (components/buttons/carousel/...)
        // is loaded and flattened before it ever leaves this method.
        return detailResultMapper.toDetailResult(template);
    }

    public TemplateDetailResult getByNameAndLanguage(
            Long projectId, String name, String language, String wabaId) {
        log.info("Fetching template name={} language={} projectId={}", name, language, projectId);
        WhatsappTemplate template = queryService.getByNameLanguageAndWaba(projectId, name, language, wabaId);
        return detailResultMapper.toDetailResult(template);
    }

    public Page<TemplateSummaryResult> list(TemplateListQuery query) {
        log.info("Listing templates projectId={} status={} category={} wabaPhoneNumberId={} needsInput={}",
                query.projectId(), query.status(), query.category(), query.wabaPhoneNumberId(), query.needsInput());
        // A number lists its own WABA's templates: WhatsApp sends a template only from the WABA that owns it.
        String wabaId = query.wabaPhoneNumberId() == null ? null : wabaNumbers.wabaIdOfNumber(
                query.wabaPhoneNumberId(), new TenantScope(query.organizationId(), query.projectId()));
        return resultMapper.toPage(queryService.listByProject(query.projectId(), query.status(), query.category(),
                query.search(), wabaId, query.needsInput(), query.page(), query.size(), query.sortBy(),
                query.sortDir()));
    }
}
