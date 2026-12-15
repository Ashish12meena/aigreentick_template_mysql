package com.apargo.services.template.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.apargo.services.template.domain.enums.CardComponentFormat;
import com.apargo.services.template.domain.enums.CardComponentType;
import com.apargo.services.template.domain.enums.ComponentFormat;
import com.apargo.services.template.domain.enums.ComponentType;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.TemplateStatus;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselCard;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselCardComponent;
import com.apargo.services.template.domain.model.WhatsappTemplateComponent;
import com.apargo.services.template.domain.repository.WhatsappTemplateQueryRepository;

/**
 * Which templates the sync's media-copy step picks up: approved, with a media header or media
 * carousel card that has no {@code media_url}.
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
class MissingMediaCopyQueryMySqlTest {

    private static final long PROJECT = 101L;
    private static final String WABA = "109876543210";

    @Autowired private WhatsappTemplateQueryRepository repository;
    @Autowired private TemplateQueryServiceImpl service;

    @AfterEach
    void cleanUp() {
        repository.deleteAll();
    }

    @Test
    void approvedTemplatesWithAnUncopiedMediaSlotAreFound() {
        long headerMissing = save("header_missing", TemplateStatus.APPROVED, header(ComponentFormat.IMAGE, null));
        long headerBlank = save("header_blank", TemplateStatus.APPROVED, header(ComponentFormat.VIDEO, ""));
        long cardMissing = save("card_missing", TemplateStatus.APPROVED, carousel("https://copied", null));

        save("header_copied", TemplateStatus.APPROVED, header(ComponentFormat.IMAGE, "https://copied"));
        save("cards_copied", TemplateStatus.APPROVED, carousel("https://a", "https://b"));
        save("text_header", TemplateStatus.APPROVED, header(ComponentFormat.TEXT, null));
        save("pending", TemplateStatus.PENDING, header(ComponentFormat.IMAGE, null));
        save("body_only", TemplateStatus.APPROVED, body());

        assertThat(service.findApprovedIdsMissingMediaCopy(PROJECT, WABA))
                .containsExactlyInAnyOrder(headerMissing, headerBlank, cardMissing);
        assertThat(service.findApprovedIdsMissingMediaCopy(PROJECT, "other-waba")).isEmpty();
        assertThat(service.findApprovedIdsMissingMediaCopy(999L, WABA)).isEmpty();
    }

    @Test
    void approvedAuthenticationTemplatesWithoutMetasTextAreFound() {
        long bodyMissing = saveAuth("auth_body", TemplateStatus.APPROVED, text(ComponentType.BODY, null));
        long footerMissing = saveAuth("auth_footer", TemplateStatus.APPROVED,
                text(ComponentType.BODY, "x"), text(ComponentType.FOOTER, ""));

        saveAuth("auth_complete", TemplateStatus.APPROVED,
                text(ComponentType.BODY, "x"), text(ComponentType.BUTTONS, null), text(ComponentType.FOOTER, "y"));
        saveAuth("auth_pending", TemplateStatus.PENDING, text(ComponentType.BODY, null));
        save("marketing_no_body_text", TemplateStatus.APPROVED, text(ComponentType.BODY, null));

        assertThat(service.findApprovedIdsMissingMediaCopy(PROJECT, WABA))
                .containsExactlyInAnyOrder(bodyMissing, footerMissing);
    }

    // ── Fixtures ──

    private static WhatsappTemplateComponent text(ComponentType type, String text) {
        WhatsappTemplateComponent c = new WhatsappTemplateComponent();
        c.setComponentType(type);
        c.setText(text);
        return c;
    }

    private long saveAuth(String name, TemplateStatus status, WhatsappTemplateComponent... components) {
        return save(name, status, TemplateCategory.AUTHENTICATION, components);
    }

    private long save(String name, TemplateStatus status, WhatsappTemplateComponent... components) {
        return save(name, status, TemplateCategory.MARKETING, components);
    }

    private long save(String name, TemplateStatus status, TemplateCategory category,
            WhatsappTemplateComponent... components) {
        WhatsappTemplate t = new WhatsappTemplate();
        t.setOrganizationId(55L);
        t.setProjectId(PROJECT);
        t.setWabaId(WABA);
        t.setName(name);
        t.setLanguage("en");
        t.setCategory(category);
        t.setStatus(status);
        t.setComponents(new ArrayList<>());
        int order = 0;
        for (WhatsappTemplateComponent c : components) {
            c.setComponentOrder(order++);
            t.addComponent(c);
        }
        return repository.saveAndFlush(t).getId();
    }

    private static WhatsappTemplateComponent header(ComponentFormat format, String mediaUrl) {
        WhatsappTemplateComponent c = new WhatsappTemplateComponent();
        c.setComponentType(ComponentType.HEADER);
        c.setFormat(format);
        c.setText(format == ComponentFormat.TEXT ? "Hi" : null);
        c.setMediaUrl(mediaUrl);
        return c;
    }

    private static WhatsappTemplateComponent body() {
        WhatsappTemplateComponent c = new WhatsappTemplateComponent();
        c.setComponentType(ComponentType.BODY);
        c.setText("Hello");
        return c;
    }

    private static WhatsappTemplateComponent carousel(String... cardUrls) {
        WhatsappTemplateComponent c = new WhatsappTemplateComponent();
        c.setComponentType(ComponentType.CAROUSEL);
        List<WhatsappTemplateCarouselCard> cards = new ArrayList<>();
        for (int i = 0; i < cardUrls.length; i++) {
            WhatsappTemplateCarouselCard card = new WhatsappTemplateCarouselCard();
            card.setCardIndex(i);
            card.setComponent(c);
            WhatsappTemplateCarouselCardComponent cc = new WhatsappTemplateCarouselCardComponent();
            cc.setComponentType(CardComponentType.HEADER);
            cc.setFormat(CardComponentFormat.IMAGE);
            cc.setMediaUrl(cardUrls[i]);
            cc.setCard(card);
            card.setCardComponents(new ArrayList<>(List.of(cc)));
            cards.add(card);
        }
        c.setCarouselCards(cards);
        return c;
    }
}
