package com.apargo.services.template.domain.service.impl;

import com.apargo.services.template.domain.enums.ComponentFormat;
import com.apargo.services.template.domain.enums.ComponentType;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.enums.VariableComponentType;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateComponent;
import com.apargo.services.template.domain.model.WhatsappTemplateVariable;
import com.apargo.services.template.domain.repository.WhatsappTemplateQueryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The template list's {@code needsInput} and WABA filters in SQL, and the row flags the list reads
 * from the entity: both must give the same answer for every kind of template.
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
@Import(TemplateQueryServiceImpl.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@EnabledIfSystemProperty(named = "template.mysql.url", matches = ".+")
class TemplateListFiltersMySqlTest {

    private static final long PROJECT = 101L;
    private static final String WABA = "109876543210";
    private static final String OTHER_WABA = "209876543210";

    @Autowired private WhatsappTemplateQueryRepository repository;
    @Autowired private TemplateQueryServiceImpl service;
    @Autowired private PlatformTransactionManager transactions;

    private long plain;
    private long withVariable;
    private long imageHeader;
    private long locationHeader;
    private long textHeader;
    private long carousel;
    private long otherWaba;

    @BeforeEach
    void templates() {
        plain = save("plain", WABA, null, false);
        withVariable = save("with_variable", WABA, null, true);
        imageHeader = save("image_header", WABA, header(ComponentFormat.IMAGE), false);
        locationHeader = save("location_header", WABA, header(ComponentFormat.LOCATION), false);
        textHeader = save("text_header", WABA, header(ComponentFormat.TEXT), false);
        carousel = save("carousel", WABA, component(ComponentType.CAROUSEL, null), false);
        otherWaba = save("other_waba", OTHER_WABA, null, false);
    }

    @AfterEach
    void cleanUp() {
        repository.deleteAll();
    }

    private static WhatsappTemplateComponent header(ComponentFormat format) {
        return component(ComponentType.HEADER, format);
    }

    private static WhatsappTemplateComponent component(ComponentType type, ComponentFormat format) {
        WhatsappTemplateComponent c = new WhatsappTemplateComponent();
        c.setComponentType(type);
        c.setFormat(format);
        c.setComponentOrder(0);
        return c;
    }

    private long save(String name, String waba, WhatsappTemplateComponent extra, boolean variable) {
        WhatsappTemplate template = new WhatsappTemplate();
        template.setOrganizationId(55L);
        template.setProjectId(PROJECT);
        template.setWabaId(waba);
        template.setName(name);
        template.setLanguage("en");
        template.setCategory(TemplateCategory.UTILITY);
        template.setStatus(TemplateStatus.APPROVED);
        WhatsappTemplateComponent body = component(ComponentType.BODY, null);
        body.setText(variable ? "Hi {{1}}" : "Thanks, you are unsubscribed.");
        body.setComponentOrder(1);
        template.addComponent(body);
        if (extra != null) {
            template.addComponent(extra);
        }
        if (variable) {
            WhatsappTemplateVariable v = new WhatsappTemplateVariable();
            v.setComponentType(VariableComponentType.BODY);
            v.setVariableIndex(1);
            v.setButtonIndex(-1);
            v.setCardIndex(-1);
            template.addVariable(v);
        }
        return repository.saveAndFlush(template).getId();
    }

    private List<Long> ids(String wabaId, Boolean needsInput) {
        return service.listByProject(PROJECT, TemplateStatus.APPROVED, null, null, wabaId, needsInput, 0, 100, "name",
                "asc").map(WhatsappTemplate::getId).getContent();
    }

    @Test
    void needsInputFalseKeepsOnlyTemplatesThatCanBeSentAsTheyAre() {
        assertThat(ids(null, false)).containsExactlyInAnyOrder(plain, textHeader, otherWaba);
    }

    @Test
    void needsInputTrueKeepsVariablesMediaOrLocationHeadersAndCarousels() {
        assertThat(ids(null, true)).containsExactlyInAnyOrder(withVariable, imageHeader, locationHeader, carousel);
    }

    @Test
    void noNeedsInputFilterListsEverything() {
        assertThat(ids(null, null)).hasSize(7);
    }

    @Test
    void theWabaFilterKeepsOnlyThatWabasTemplates() {
        assertThat(ids(OTHER_WABA, null)).containsExactly(otherWaba);
        assertThat(ids(WABA, false)).containsExactlyInAnyOrder(plain, textHeader);
    }

    @Test
    void theRowFlagsAgreeWithTheSqlFilter() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            Page<WhatsappTemplate> all = service.listByProject(PROJECT, null, null, null, null, null, 0, 100, "name",
                    "asc");
            List<Long> needInput = ids(null, true);
            for (WhatsappTemplate t : all) {
                assertThat(t.needsInput()).as(t.getName()).isEqualTo(needInput.contains(t.getId()));
            }
            assertThat(all.getContent()).filteredOn(WhatsappTemplate::hasVariables)
                    .extracting(WhatsappTemplate::getId).containsExactly(withVariable);
        });
    }

    @Test
    void theCountMatchesTheFilteredRows() {
        Page<WhatsappTemplate> page = service.listByProject(PROJECT, null, null, null, WABA, false, 0, 1, "name",
                "asc");

        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).hasSize(1);
    }
}
