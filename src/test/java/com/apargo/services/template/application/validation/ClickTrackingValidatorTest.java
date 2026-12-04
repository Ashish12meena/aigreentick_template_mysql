package com.apargo.services.template.application.validation;

import static com.apargo.services.template.ProductCarouselFixtures.button;
import static com.apargo.services.template.ProductCarouselFixtures.buttons;
import static com.apargo.services.template.ProductCarouselFixtures.card;
import static com.apargo.services.template.ProductCarouselFixtures.mediaHeader;
import static com.apargo.services.template.ProductCarouselFixtures.productCard;
import static com.apargo.services.template.ProductCarouselFixtures.template;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.apargo.services.template.api.request.BaseTemplateRequestDto;
import com.apargo.services.template.api.request.TemplateShortLinkRequestDto;
import com.apargo.services.template.api.request.WhatsappTemplateButtonRequestDto;
import com.apargo.services.template.api.request.WhatsappTemplateComponentRequestDto;
import com.apargo.services.template.api.request.WhatsappTemplateVariablesRequestDto;
import com.apargo.services.template.domain.enums.ButtonType;
import com.apargo.services.template.domain.enums.ComponentType;
import com.apargo.services.template.domain.enums.TemplateCategory;
import com.apargo.services.template.domain.enums.VariableComponentType;
import com.apargo.services.template.infrastructure.config.properties.ClickTrackingProperties;

/** Doc 84 §4.2: shortLinks[] must name tracked URL buttons that really use the short link. */
class ClickTrackingValidatorTest {

    private static final String LINK = "5b0c1f1e-2c1d-4a43-9d0e-0c6f3b1f2a10";
    private static final String OTHER_LINK = "6c1d2f2f-3d2e-4b54-8e1f-1d7a4c2a3b21";
    private static final String BASE = "https://go.example.com";

    private final ClickTrackingValidator validator = new ClickTrackingValidator(properties(BASE));

    @Test
    void aTrackedUrlButtonIsValid() {
        assertThatCode(() -> validator.validate(urlButtons(BASE + "/s/2Kjvori/{{1}}"),
                List.of(variable(-1, 0, "tracking_value_0", "ORD123")), List.of(link(-1, 0, LINK, "2Kjvori"))))
                .doesNotThrowAnyException();
    }

    @Test
    void noShortLinksIsNothingToCheck() {
        assertThat(codes(urlButtons("https://shop.example.com/{{1}}"), null, null)).isEmpty();
        assertThat(codes(urlButtons("https://shop.example.com/{{1}}"), null, List.of())).isEmpty();
    }

    @Test
    void theUrlMustBeTheShortLinkOnTheConfiguredBase() {
        assertThat(codes(urlButtons("https://evil.example.com/s/2Kjvori/{{1}}"), null,
                List.of(link(-1, 0, LINK, "2Kjvori")))).containsExactly("CLICK_LINK_URL_MISMATCH");
        assertThat(codes(urlButtons(BASE + "/s/OTHER/{{1}}"), null,
                List.of(link(-1, 0, LINK, "2Kjvori")))).containsExactly("CLICK_LINK_URL_MISMATCH");
    }

    @Test
    void aTrailingSlashOnTheBaseDoesNotMatter() {
        ClickTrackingValidator slash = new ClickTrackingValidator(properties(BASE + "/"));
        List<Violation> violations = new ArrayList<>();
        slash.validate(urlButtons(BASE + "/s/2Kjvori/{{1}}"), null, List.of(link(-1, 0, LINK, "2Kjvori")), violations);
        assertThat(violations).isEmpty();
    }

    @Test
    void withoutABaseOnlyThePathIsChecked() {
        ClickTrackingValidator unset = new ClickTrackingValidator(properties(""));
        List<Violation> violations = new ArrayList<>();
        unset.validate(urlButtons("http://146.88.24.123:5004/s/2Kjvori/{{1}}"), null,
                List.of(link(-1, 0, LINK, "2Kjvori")), violations);
        assertThat(violations).isEmpty();
    }

    @Test
    void theButtonMustBeAUrlButton() {
        WhatsappTemplateButtonRequestDto reply = new WhatsappTemplateButtonRequestDto();
        reply.setType(ButtonType.QUICK_REPLY);
        reply.setText("Stop");
        assertThat(codes(withButtons(reply), null, List.of(link(-1, 0, LINK, "2Kjvori"))))
                .containsExactly("CLICK_LINK_NOT_URL_BUTTON");
    }

    @Test
    void aMissingButtonIsNotAUrlButton() {
        assertThat(codes(urlButtons(BASE + "/s/2Kjvori/{{1}}"), null, List.of(link(-1, 3, LINK, "2Kjvori"))))
                .containsExactly("CLICK_LINK_NOT_URL_BUTTON");
    }

    @Test
    void aDeclaredIndexIsUsedOverThePosition() {
        WhatsappTemplateButtonRequestDto url = urlButton(BASE + "/s/2Kjvori/{{1}}");
        url.setIndex(1);
        assertThat(codes(withButtons(url), null, List.of(link(-1, 1, LINK, "2Kjvori")))).isEmpty();
        assertThat(codes(withButtons(url), null, List.of(link(-1, 0, LINK, "2Kjvori"))))
                .containsExactly("CLICK_LINK_NOT_URL_BUTTON");
    }

    @Test
    void twoEntriesMayNotShareAButtonOrALink() {
        BaseTemplateRequestDto two = withButtons(urlButton(BASE + "/s/A1/{{1}}"), urlButton(BASE + "/s/A2/{{1}}"));
        assertThat(codes(two, null, List.of(link(-1, 0, LINK, "A1"), link(-1, 0, OTHER_LINK, "A1"))))
                .contains("CLICK_LINK_DUPLICATE");
        assertThat(codes(two, null, List.of(link(-1, 0, LINK, "A1"), link(-1, 1, LINK, "A2"))))
                .containsExactly("CLICK_LINK_DUPLICATE");
    }

    @Test
    void theVariableLabelMustNameTheButton() {
        assertThat(codes(urlButtons(BASE + "/s/2Kjvori/{{1}}"),
                List.of(variable(-1, 0, "tracking_value", "ORD123")), List.of(link(-1, 0, LINK, "2Kjvori"))))
                .containsExactly("CLICK_LINK_LABEL");
    }

    @Test
    void theSampleMayNotCarryAQueryString() {
        assertThat(codes(urlButtons(BASE + "/s/2Kjvori/{{1}}"),
                List.of(variable(-1, 0, "tracking_value_0", "ORD123?clicked_by=919999999999")),
                List.of(link(-1, 0, LINK, "2Kjvori"))))
                .containsExactly("CLICK_LINK_LABEL_VALUE");
    }

    @Test
    void aMediaCarouselCardButtonCanBeTracked() {
        var cardOne = card(mediaHeader(), buttons(button(ButtonType.URL, "Shop", BASE + "/s/C1/{{1}}")));
        var cardTwo = card(mediaHeader(), buttons(button(ButtonType.URL, "Shop", BASE + "/s/C2/{{1}}")));
        BaseTemplateRequestDto carousel = template(TemplateCategory.MARKETING, cardOne, cardTwo);

        assertThat(codes(carousel, List.of(variable(1, 0, "tracking_value_c1_0", "SKU9")),
                List.of(link(1, 0, LINK, "C2")))).isEmpty();
        assertThat(codes(carousel, null, List.of(link(1, 0, LINK, "C1"))))
                .containsExactly("CLICK_LINK_URL_MISMATCH");
    }

    @Test
    void aProductCarouselCannotBeTracked() {
        assertThat(codes(template(TemplateCategory.MARKETING, productCard(), productCard()), null,
                List.of(link(0, 0, LINK, "P1")))).containsExactly("CLICK_LINK_PRODUCT_CAROUSEL");
    }

    @Test
    void labelsCarryTheButtonPosition() {
        assertThat(ClickTrackingValidator.labelFor(-1, 0)).isEqualTo("tracking_value_0");
        assertThat(ClickTrackingValidator.labelFor(2, 1)).isEqualTo("tracking_value_c2_1");
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private List<String> codes(BaseTemplateRequestDto template, List<WhatsappTemplateVariablesRequestDto> variables,
                               List<TemplateShortLinkRequestDto> links) {
        List<Violation> violations = new ArrayList<>();
        validator.validate(template, variables, links, violations);
        return violations.stream().map(Violation::code).toList();
    }

    private static ClickTrackingProperties properties(String base) {
        ClickTrackingProperties p = new ClickTrackingProperties();
        p.setShortLinkBaseUrl(base);
        return p;
    }

    private static TemplateShortLinkRequestDto link(int card, int button, String id, String code) {
        return new TemplateShortLinkRequestDto(button, card, id, code);
    }

    private static WhatsappTemplateVariablesRequestDto variable(int card, int button, String label, String sample) {
        WhatsappTemplateVariablesRequestDto v = new WhatsappTemplateVariablesRequestDto();
        v.setComponentType(VariableComponentType.BUTTON);
        v.setVariableIndex(1);
        v.setButtonIndex(button);
        v.setCardIndex(card);
        v.setLabel(label);
        v.setLabelValue(sample);
        return v;
    }

    private static WhatsappTemplateButtonRequestDto urlButton(String url) {
        WhatsappTemplateButtonRequestDto b = new WhatsappTemplateButtonRequestDto();
        b.setType(ButtonType.URL);
        b.setText("Shop now");
        b.setUrl(url);
        return b;
    }

    private static BaseTemplateRequestDto urlButtons(String url) {
        return withButtons(urlButton(url));
    }

    private static BaseTemplateRequestDto withButtons(WhatsappTemplateButtonRequestDto... buttons) {
        WhatsappTemplateComponentRequestDto body = new WhatsappTemplateComponentRequestDto();
        body.setType(ComponentType.BODY);
        body.setText("Our Diwali sale is live!");
        WhatsappTemplateComponentRequestDto row = new WhatsappTemplateComponentRequestDto();
        row.setType(ComponentType.BUTTONS);
        row.setButtons(new ArrayList<>(List.of(buttons)));

        BaseTemplateRequestDto template = new BaseTemplateRequestDto();
        template.setName("diwali_offer");
        template.setLanguage("en");
        template.setCategory(TemplateCategory.MARKETING);
        template.setComponents(new ArrayList<>(List.of(body, row)));
        return template;
    }
}
