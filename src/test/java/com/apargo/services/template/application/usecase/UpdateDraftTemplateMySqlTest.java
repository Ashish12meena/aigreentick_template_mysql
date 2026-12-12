package com.apargo.services.template.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.apargo.services.template.api.mapper.CreateTemplateApiMapper;
import com.apargo.services.template.api.request.CreateTemplateRequestDto;
import com.apargo.services.template.application.audit.TemplateAuditEvents;
import com.apargo.services.template.application.dto.result.TemplateResult;
import com.apargo.services.template.application.mapper.WhatsappTemplateMapper;
import com.apargo.services.template.application.service.ShortLinkAttachmentService;
import com.apargo.services.template.application.validation.ClickTrackingValidator;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.repository.WhatsappTemplateCommandRepository;
import com.apargo.services.template.domain.service.TemplateHistoryRecorder;
import com.apargo.services.template.domain.service.impl.TemplateCommandServiceImpl;
import com.apargo.services.template.domain.service.impl.TemplateQueryServiceImpl;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Saving a draft again must not trip the unique keys of its own child rows.
 *
 * <p>The draft update replaces the components and variables. Hibernate runs inserts before
 * deletes in one flush, so without a flush in between, the new BODY component and button variable
 * collided with the old ones on {@code uk_template_component} / {@code uk_var}: a 409 CONFLICT
 * ("A resource with the same identifier already exists") on a second save of the same draft.
 * Only a real database checks those keys, so this runs against MySQL.
 *
 * <p>Runs only when {@code template.mysql.url} is set. Never point it at the live database: the
 * schema is created and dropped by Hibernate. Use a throwaway server, e.g.
 * <pre>
 * ./mvnw test -Dtest=UpdateDraftTemplateMySqlTest \
 *     -Dtemplate.mysql.url='jdbc:mysql://127.0.0.1:3407/draft_test?createDatabaseIfNotExist=true&amp;allowPublicKeyRetrieval=true&amp;useSSL=false'
 * </pre>
 */
@DataJpaTest(properties = {
        "spring.config.import=",
        "spring.datasource.url=${template.mysql.url}",
        "spring.datasource.username=${template.mysql.user:root}",
        "spring.datasource.password=${template.mysql.password:}",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ UpdateDraftTemplateUseCaseImpl.class, TemplateCommandServiceImpl.class, TemplateHistoryRecorder.class,
        TemplateQueryServiceImpl.class, WhatsappTemplateMapper.class, ClickTrackingValidator.class,
        ShortLinkAttachmentService.class, CreateTemplateApiMapper.class })
@Transactional(propagation = Propagation.NOT_SUPPORTED) // each save commits, as in production
@EnabledIfSystemProperty(named = "template.mysql.url", matches = ".+")
class UpdateDraftTemplateMySqlTest {

    private static final long ORG = 55L;
    private static final long PROJECT = 101L;
    private static final String WABA = "109876543210";

    /** The body of the failing request (draft 3667), as the template builder sent it. */
    private static final String BODY = """
            {"template":{"name":"some_testing_again_","language":"en","category":"MARKETING","components":[
              {"type":"BODY","text":"Hi htere this is an test template by jatin "},
              {"type":"BUTTONS","buttons":[{"type":"URL","text":"https://github.com/",
                "url":"http://146.88.24.123:5004/s/fbxuenW/{{1}}",
                "example":["http://146.88.24.123:5004/s/fbxuenW/ORD123?clicked_by=919999999999"]}]}]},
             "variables":[{"componentType":"BUTTON","variableIndex":1,"label":"tracking_value",
               "labelValue":"ORD123?clicked_by=919999999999","buttonIndex":0,"cardIndex":-1}],
             "clickTracking":true,
             "shortLinks":[{"buttonIndex":0,"shortLinkId":"98902194-051c-457d-b4d1-de45ff32d5ca",
               "originalUrl":"https://github.com/"}]}
            """;

    @Autowired UpdateDraftTemplateUseCaseImpl useCase;
    @Autowired CreateTemplateApiMapper apiMapper;
    @Autowired WhatsappTemplateCommandRepository repository;
    @Autowired TransactionTemplate tx;

    @MockitoBean TemplateAuditEvents audit;

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Test
    void savingTheSameDraftTwiceSucceeds() throws Exception {
        Long id = emptyDraft();
        CreateTemplateRequestDto request = json.readValue(BODY, CreateTemplateRequestDto.class);

        useCase.execute(apiMapper.toUpdateCommand(request, id, PROJECT, ORG, WABA));
        TemplateResult second = useCase.execute(apiMapper.toUpdateCommand(request, id, PROJECT, ORG, WABA));

        assertThat(second.getShortLinks()).hasSize(1);
        tx.executeWithoutResult(s -> {
            WhatsappTemplate saved = repository.findById(id).orElseThrow();
            assertThat(saved.getComponents()).hasSize(2);
            assertThat(saved.getVariables()).hasSize(1);
            assertThat(saved.getShortLinks()).hasSize(1);
        });
    }

    private Long emptyDraft() {
        return tx.execute(s -> {
            WhatsappTemplate t = new WhatsappTemplate();
            t.setOrganizationId(ORG);
            t.setProjectId(PROJECT);
            t.setWabaId(WABA);
            t.setName("some_testing_again_");
            t.setLanguage("en");
            t.setCategory(TemplateCategory.MARKETING);
            t.setStatus(TemplateStatus.DRAFT);
            return repository.save(t).getId();
        });
    }
}
