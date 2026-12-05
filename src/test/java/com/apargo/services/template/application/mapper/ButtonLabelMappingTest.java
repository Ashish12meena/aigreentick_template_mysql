package com.apargo.services.template.application.mapper;

import com.apargo.services.template.api.request.BaseTemplateRequestDto;
import com.apargo.services.template.api.request.SyncTemplateRequest;
import com.apargo.services.template.common.util.helper.FacebookJsonMapper;
import com.apargo.services.template.common.util.helper.MetaTemplateJson;
import com.apargo.services.template.domain.enums.ButtonType;
import com.apargo.services.template.domain.enums.ComponentType;
import com.apargo.services.template.domain.enums.OtpType;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateButton;
import com.apargo.services.template.domain.model.WhatsappTemplateComponent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OTP and COPY_CODE buttons may come without a label, but whatsapp_template_buttons.text is
 * NOT NULL: a null label made the insert fail, and the API answered 409 CONFLICT
 * ("A resource with the same identifier already exists"). The stored row now gets Meta's
 * default label; the body sent to Meta is unchanged.
 */
class ButtonLabelMappingTest {

    /** A limited-time offer whose COPY_CODE button has no text, as an API caller may send it. */
    private static final String REQUEST_WITHOUT_LABEL = """
            {"name":"lto_no_label","language":"en","category":"MARKETING","components":[
              {"type":"LIMITED_TIME_OFFER","limitedTimeOffer":{"text":"Expiring offer!","hasExpiration":true}},
              {"type":"BODY","text":"Our sale is live."},
              {"type":"BUTTONS","buttons":[
                {"type":"COPY_CODE","example":["DIWALI50"]},
                {"type":"URL","text":"Shop now","url":"https://example.com/shop"}]}]}""";

    /** Meta's GET shape: the COPY_CODE button carries no text. */
    private static final String META_LTO = """
            {"name":"lto","language":"en","status":"APPROVED","category":"MARKETING","id":"77",
             "components":[
               {"type":"LIMITED_TIME_OFFER","limited_time_offer":{"text":"Expiring offer!","has_expiration":true}},
               {"type":"BODY","text":"Good news"},
               {"type":"BUTTONS","buttons":[{"type":"COPY_CODE","example":"CARIBE25"},
                                            {"type":"URL","text":"Book now!","url":"https://x.example.com"}]}]}""";

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    @Test
    void aCopyCodeButtonWithoutTextIsStoredWithMetasDefaultLabel() throws Exception {
        BaseTemplateRequestDto request = json.readValue(REQUEST_WITHOUT_LABEL, BaseTemplateRequestDto.class);

        List<WhatsappTemplateComponent> components =
                new WhatsappTemplateMapper().mapComponents(request.getComponents(), new WhatsappTemplate());

        List<WhatsappTemplateButton> buttons = buttons(components);
        assertThat(buttons).extracting(WhatsappTemplateButton::getText)
                .containsExactly("Copy offer code", "Shop now");
    }

    @Test
    void theBodySentToMetaKeepsTheButtonWithoutALabel() throws Exception {
        BaseTemplateRequestDto request = json.readValue(REQUEST_WITHOUT_LABEL, BaseTemplateRequestDto.class);

        JsonNode copyCode = json.readTree(MetaTemplateJson.write(request))
                .path("components").get(2).path("buttons").get(0);

        assertThat(copyCode.path("type").asText()).isEqualTo("COPY_CODE");
        assertThat(copyCode.path("text").isMissingNode() || copyCode.path("text").isNull())
                .as("Meta gets no label it was not sent").isTrue();
    }

    @Test
    void syncStoresTheDefaultLabelForMetasCopyCodeButton() throws Exception {
        SyncTemplateRequest request = FacebookJsonMapper.mapper()
                .treeToValue(json.readTree(META_LTO), SyncTemplateRequest.class);

        WhatsappTemplate template = new TemplateSyncMapper()
                .fromFacebookTemplate(request, 438L, 5L, "1433508011972817");

        assertThat(buttons(template.getComponents())).extracting(WhatsappTemplateButton::getText)
                .containsExactly("Copy offer code", "Book now!");
    }

    @Test
    void storedTextKeepsAGivenLabelAndFillsOnlyOtpAndCopyCode() {
        assertThat(WhatsappTemplateButton.storedText(ButtonType.COPY_CODE, null, "Get code")).isEqualTo("Get code");
        assertThat(WhatsappTemplateButton.storedText(ButtonType.COPY_CODE, null, "  ")).isEqualTo("Copy offer code");
        assertThat(WhatsappTemplateButton.storedText(ButtonType.OTP, OtpType.COPY_CODE, null)).isEqualTo("Copy code");
        assertThat(WhatsappTemplateButton.storedText(ButtonType.OTP, OtpType.ONE_TAP, null)).isEqualTo("Autofill");
        assertThat(WhatsappTemplateButton.storedText(ButtonType.OTP, OtpType.ZERO_TAP, null)).isEqualTo("Autofill");
        assertThat(WhatsappTemplateButton.storedText(ButtonType.URL, null, null))
                .as("other types are left to the validator").isNull();
    }

    private static List<WhatsappTemplateButton> buttons(List<WhatsappTemplateComponent> components) {
        return components.stream()
                .filter(c -> c.getComponentType() == ComponentType.BUTTONS)
                .findFirst().orElseThrow()
                .getButtons();
    }
}
