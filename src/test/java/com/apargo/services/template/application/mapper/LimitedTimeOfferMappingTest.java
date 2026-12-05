package com.apargo.services.template.application.mapper;

import com.apargo.services.template.api.request.BaseTemplateRequestDto;
import com.apargo.services.template.api.request.SyncTemplateRequest;
import com.apargo.services.template.application.validation.ButtonValidator;
import com.apargo.services.template.application.validation.CategoryValidator;
import com.apargo.services.template.application.validation.PlaceholderValidator;
import com.apargo.services.template.application.validation.TemplateIdentityValidator;
import com.apargo.services.template.application.validation.TemplateStructureValidator;
import com.apargo.services.template.application.validation.TemplateValidationService;
import com.apargo.services.template.application.validation.Violation;
import com.apargo.services.template.common.exception.TemplateRuleViolationException;
import com.apargo.services.template.common.util.helper.FacebookJsonMapper;
import com.apargo.services.template.common.util.helper.MetaTemplateJson;
import com.apargo.services.template.domain.enums.ComponentType;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateComponent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * LIMITED_TIME_OFFER: Meta refuses the component unless it carries
 * {@code limited_time_offer} ("missing expected field(s) (limited_time_offer)").
 */
class LimitedTimeOfferMappingTest {

    /** The builder's request body, as sent to POST /api/v1/templates. */
    private static final String BUILDER_REQUEST = """
            {"name":"sdssds","language":"en","category":"MARKETING","components":[
              {"type":"LIMITED_TIME_OFFER","text":"sdsdssdds",
               "limitedTimeOffer":{"text":"sdsdssdds","hasExpiration":true}},
              {"type":"BODY","text":"sdssd"},
              {"type":"BUTTONS","buttons":[
                {"type":"COPY_CODE","text":"Copy offer code","example":["dssdsds"]},
                {"type":"URL","text":"sdsdsdsd","url":"https://github.com/"}]}]}""";

    /** Meta's GET shape for an LTO template. */
    private static final String META_LTO = """
            {"name":"lto","language":"en","status":"APPROVED","category":"MARKETING","id":"77",
             "components":[
               {"type":"LIMITED_TIME_OFFER","limited_time_offer":{"text":"Expiring offer!","has_expiration":true}},
               {"type":"BODY","text":"Good news"},
               {"type":"BUTTONS","buttons":[{"type":"COPY_CODE","example":"CARIBE25"},
                                            {"type":"URL","text":"Book now!","url":"https://x.example.com"}]}]}""";

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final TemplateValidationService validation = new TemplateValidationService(
            new TemplateIdentityValidator(), new TemplateStructureValidator(), new PlaceholderValidator(),
            new ButtonValidator(), new CategoryValidator());

    @Test
    void theBodySentToMetaCarriesLimitedTimeOffer() throws Exception {
        BaseTemplateRequestDto request = json.readValue(BUILDER_REQUEST, BaseTemplateRequestDto.class);
        assertThatCode(() -> validation.validate(request)).doesNotThrowAnyException();

        JsonNode lto = json.readTree(MetaTemplateJson.write(request)).path("components").get(0);

        assertThat(lto.path("type").asText()).isEqualTo("LIMITED_TIME_OFFER");
        assertThat(lto.path("limited_time_offer").path("text").asText()).isEqualTo("sdsdssdds");
        assertThat(lto.path("limited_time_offer").path("has_expiration").asBoolean()).isTrue();
        assertThat(lto.has("text")).as("component-level text is not Meta's shape").isFalse();
    }

    @Test
    void aComponentWithoutLimitedTimeOfferIsRejectedBeforeMeta() throws Exception {
        BaseTemplateRequestDto request = json.readValue(
                BUILDER_REQUEST.replace(",\n   \"limitedTimeOffer\":{\"text\":\"sdsdssdds\",\"hasExpiration\":true}", ""),
                BaseTemplateRequestDto.class);
        assertThat(request.getComponents().get(0).getLimitedTimeOffer()).isNull();

        assertThat(codes(request)).contains("META_LTO_REQUIRED");
    }

    @Test
    void anExpiringOfferWithoutACopyCodeButtonIsRejected() throws Exception {
        BaseTemplateRequestDto request = json.readValue(BUILDER_REQUEST, BaseTemplateRequestDto.class);
        request.getComponents().get(2).getButtons().remove(0);

        assertThat(codes(request)).contains("META_LTO_EXPIRATION_NEEDS_COPY_CODE");
    }

    @Test
    void syncKeepsTheOfferTextAndExpiration() throws Exception {
        SyncTemplateRequest request = FacebookJsonMapper.mapper()
                .treeToValue(json.readTree(META_LTO), SyncTemplateRequest.class);
        WhatsappTemplate template = new TemplateSyncMapper()
                .fromFacebookTemplate(request, 438L, 5L, "1433508011972817");

        WhatsappTemplateComponent lto = template.getComponents().stream()
                .filter(c -> c.getComponentType() == ComponentType.LIMITED_TIME_OFFER)
                .findFirst().orElseThrow();
        assertThat(lto.getText()).isEqualTo("Expiring offer!");
        assertThat(lto.getHasExpiration()).isTrue();
    }

    private List<String> codes(BaseTemplateRequestDto template) {
        TemplateRuleViolationException e = catchThrowableOfType(TemplateRuleViolationException.class,
                () -> validation.validate(template));
        assertThat(e).as("expected a rule violation").isNotNull();
        return e.getViolations().stream().map(Violation::code).toList();
    }
}
