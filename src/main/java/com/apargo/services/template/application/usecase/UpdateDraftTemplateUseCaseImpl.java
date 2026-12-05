package com.apargo.services.template.application.usecase;

import com.apargo.services.template.application.validation.ClickTrackingValidator;
import com.apargo.services.template.application.service.ShortLinkAttachmentService;
import com.apargo.services.template.application.dto.result.ShortLinkResult;
import com.apargo.services.template.application.port.in.UpdateDraftTemplateUseCase;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.apargo.services.template.api.request.BaseTemplateRequestDto;
import com.apargo.services.template.application.audit.TemplateAuditEvents;
import com.apargo.services.template.application.audit.TemplateAuditSnapshot;
import com.apargo.services.template.application.dto.command.UpdateDraftTemplateCommand;
import com.apargo.services.template.application.dto.result.TemplateResult;
import com.apargo.services.template.application.mapper.WhatsappTemplateMapper;
import com.apargo.services.template.common.util.helper.MetaTemplateJson;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateComponent;
import com.apargo.services.template.domain.model.WhatsappTemplateVariable;
import com.apargo.services.template.domain.service.TemplateCommandService;
import com.apargo.services.template.domain.service.TemplateQueryService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@RequiredArgsConstructor
public class UpdateDraftTemplateUseCaseImpl implements UpdateDraftTemplateUseCase {

    private final TemplateQueryService queryService;
    private final TemplateCommandService commandService;
    private final WhatsappTemplateMapper templateMapper;
    private final TemplateAuditEvents audit;
    private final ClickTrackingValidator clickTrackingValidator;
    private final ShortLinkAttachmentService shortLinks;

    /**
     * Updates an existing DRAFT template's components, variables, and metadata.
     * Only DRAFT templates can be updated — submitted/approved ones are immutable.
     *
     * Flow:
     *   1. Verify template exists and is in DRAFT status
     *   2. Update basic metadata fields
     *   3. Re-serialize submission payload
     *   4. Clear and replace components (orphanRemoval handles DB cleanup)
     *   5. Clear and replace variables
     *   6. Save updated entity
     */
    @Transactional
    public TemplateResult execute(UpdateDraftTemplateCommand command) {

        log.info("Updating draft template id={} projectId={}", command.getTemplateId(), command.getProjectId());

        // Step 1: Fetch and validate it's a DRAFT
        WhatsappTemplate existing = queryService.getDraftByIdAndProject(
                command.getTemplateId(), command.getProjectId());
        TemplateAuditSnapshot before = TemplateAuditSnapshot.of(existing);

        BaseTemplateRequestDto templateReq = command.getTemplateData();
        clickTrackingValidator.validate(templateReq, command.getVariables(), command.getShortLinks());
        shortLinks.ensureNotInUse(command.getShortLinks(), existing.getId());

        // Step 2: Update basic fields

        commandService.ensureNoDuplicate(
                command.getWabaId(), templateReq.getName(), templateReq.getLanguage(),
                command.getTemplateId());

        existing.setName(templateReq.getName());
        existing.setCategory(templateReq.getCategory());
        existing.setLanguage(templateReq.getLanguage());
        existing.setWabaId(command.getWabaId());

        // Step 3: Re-serialize submission payload
        String payload = MetaTemplateJson.write(templateReq);
        existing.setSubmissionPayload(payload);

        // Step 4: Remove the old components and variables (orphanRemoval deletes them), and flush
        // before adding the new ones. Hibernate runs inserts before deletes in one flush, so a new
        // row with the same key as an old one (the BODY component, a button variable) would hit
        // uk_template_component / uk_var while the old row is still there: a 409 on every save
        // of an unchanged draft.
        existing.getComponents().clear();
        existing.getVariables().clear();
        commandService.flush();

        // Step 4b: New components
        if (templateReq.getComponents() != null && !templateReq.getComponents().isEmpty()) {
            List<WhatsappTemplateComponent> newComponents = templateMapper
                    .mapComponents(templateReq.getComponents(), existing);
            newComponents.forEach(existing::addComponent);
        }

        // Step 5: New variables
        if (command.getVariables() != null && !command.getVariables().isEmpty()) {
            List<WhatsappTemplateVariable> newVariables = templateMapper
                    .mapVariables(command.getVariables(), existing);
            newVariables.forEach(existing::addVariable);
        }

        // Step 5b: Short links (doc 84): the draft's links become the requested ones.
        shortLinks.replaceOnDraft(existing, command.getShortLinks(), commandService::flush);

        // Step 6: Save
        WhatsappTemplate saved = commandService.save(existing);
        commandService.flush(); // run @PreUpdate so the response carries the new updatedAt

        int componentCount = saved.getComponents() != null ? saved.getComponents().size() : 0;
        int variableCount = saved.getVariables() != null ? saved.getVariables().size() : 0;
        log.info("Draft template updated id={} components={} variables={}",
                saved.getId(), componentCount, variableCount);

        // Published only if this transaction commits.
        audit.templateUpdated(before, saved);
        TemplateResult result = templateMapper.mapToTemplateResponse(saved);
        List<ShortLinkResult> links = ShortLinkResult.listOf(saved.getShortLinks());
        result.setClickTracking(!links.isEmpty());
        result.setShortLinks(links);
        return result;
    }
}
