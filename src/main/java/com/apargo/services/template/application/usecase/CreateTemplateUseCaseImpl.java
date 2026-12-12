package com.apargo.services.template.application.usecase;

import com.apargo.services.template.application.validation.MediaHandleRule;

import com.apargo.services.template.application.validation.ClickTrackingValidator;
import com.apargo.services.template.application.service.ShortLinkAttachmentService;
import com.apargo.services.template.application.dto.result.ShortLinkResult;
import java.util.List;
import com.apargo.services.template.application.port.in.CreateTemplateUseCase;

import org.springframework.stereotype.Service;

import com.apargo.services.template.api.request.BaseTemplateRequestDto;
import com.apargo.services.template.application.audit.TemplateAuditEvents;
import com.apargo.services.template.application.audit.TemplateAuditSnapshot;
import com.apargo.services.template.application.dto.command.CreateTemplateCommand;
import com.apargo.services.template.application.dto.result.TemplateResult;
import com.apargo.services.template.application.mapper.WhatsappTemplateMapper;
import com.apargo.services.template.application.service.MetaTemplateSubmissionService;
import com.apargo.services.template.application.validation.TemplateValidationService;
import com.apargo.services.template.common.util.helper.MetaTemplateJson;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.service.TemplateCommandService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@RequiredArgsConstructor
public class CreateTemplateUseCaseImpl implements CreateTemplateUseCase {

    private final TemplateCommandService commandService;
    private final WhatsappTemplateMapper templateMapper;
    private final MetaTemplateSubmissionService metaSubmission;
    private final TemplateValidationService templateValidationService;
    private final TemplateAuditEvents audit;
    private final ClickTrackingValidator clickTrackingValidator;
    private final ShortLinkAttachmentService shortLinks;

    /**
     * Creates a WhatsApp template.
     *
     * Flow:
     *   1. Validate and check no LIVE duplicate exists (DRAFT / FAILED rows
     *      with the same name do not count - they are not on Meta)
     *   2. Save: DRAFT if isDraft, otherwise SUBMITTED - committed immediately
     *   3. If isDraft=true -> return
     *   4. If isDraft=false -> submit to Meta (no transaction held meanwhile)
     *
     * <h2>Why this method is not @Transactional</h2>
     * Step 2 commits on its own (TemplateCommandService.save) before Meta is
     * called. Saving straight as SUBMITTED makes the row live, so
     * uk_waba_template_live rejects a concurrent create of the same name here -
     * before either request reaches Meta. After this point the row always
     * exists: a crash can at worst leave it SUBMITTED, which the reconciler
     * settles. It can no longer be rolled back out from under a template Meta
     * has already created.
     */
    public TemplateResult execute(CreateTemplateCommand command) {

        BaseTemplateRequestDto templateReq = command.getTemplateData();

        // Step 1: Validation and duplicate check (clean 409 before the insert;
        // the unique key is the real guarantee under concurrency)
        templateValidationService.validate(templateReq);
        clickTrackingValidator.validate(templateReq, command.getVariables(), command.getShortLinks());
        shortLinks.ensureNotInUse(command.getShortLinks(), null);

        commandService.ensureNoDuplicate(
                command.getWabaId(), templateReq.getName(), templateReq.getLanguage(), null);

        // Step 2: Build and save - committed when create() returns, with the
        // template's first status in template_status_history
        String payload = MetaTemplateJson.write(templateReq);
        MediaHandleRule.check(payload);   // clean 422 rather than a FAILED row from Meta
        WhatsappTemplate template = templateMapper.mapToTemplateEntity(
                payload, command.getProjectId(), command.getOrganizationId(), command);
        template.setStatus(command.isDraft() ? TemplateStatus.DRAFT : TemplateStatus.SUBMITTED);
        // Short links (doc 84) are saved with the template, by cascade, in the same commit.
        shortLinks.attach(template, command.getShortLinks());
        template = commandService.create(template);

        log.info("Template saved as {} id={} project={} components={} variables={}",
                template.getStatus(), template.getId(), command.getProjectId(),
                template.getComponents() != null ? template.getComponents().size() : 0,
                template.getVariables() != null ? template.getVariables().size() : 0);

        audit.templateCreated(template);

        // Step 3: Draft-only? Return early
        List<ShortLinkResult> links = ShortLinkResult.listOf(template.getShortLinks());
        if (command.isDraft()) {
            return withLinks(templateMapper.mapToTemplateResponse(template), links);
        }

        // Step 4: Submit to Meta (audited separately as TEMPLATE_SUBMITTED)
        return withLinks(metaSubmission.submitToMeta(template, payload, command.getWabaId(),
                TemplateAuditSnapshot.of(template)), links);
    }

    private static TemplateResult withLinks(TemplateResult result, List<ShortLinkResult> links) {
        result.setClickTracking(!links.isEmpty());
        result.setShortLinks(links);
        return result;
    }
}
