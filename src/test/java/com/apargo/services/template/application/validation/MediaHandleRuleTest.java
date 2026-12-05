package com.apargo.services.template.application.validation;

import com.apargo.services.template.api.request.BaseTemplateRequestDto;
import com.apargo.services.template.common.exception.TemplateRuleViolationException;
import com.apargo.services.template.common.util.helper.MetaTemplateJson;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** A media header must carry Meta's upload handle; a file URL got "invalid media sample" from Meta. */
class MediaHandleRuleTest {

    /** The builder's request that Meta refused: card headers carry media-service URLs. */
    private static final String CAROUSEL_WITH_URLS = """
            {"name":"crousel_template","language":"en","category":"MARKETING","components":[
              {"type":"BODY","text":"This is an crousel template "},
              {"type":"CAROUSEL","cards":[
                {"components":[{"type":"HEADER","format":"IMAGE","example":{"headerHandle":["http://146.88.24.123:8030/api/v1/media/serve/org-5/proj-798/image/80754419.jpg"]}},
                               {"type":"BODY","text":"HI there hwllo"},
                               {"type":"BUTTONS","buttons":[{"type":"QUICK_REPLY","text":"Checking"}]}]},
                {"components":[{"type":"HEADER","format":"IMAGE","example":{"headerHandle":["http://146.88.24.123:8030/api/v1/media/serve/org-5/proj-798/image/2589d958.jpg"]}},
                               {"type":"BODY","text":"hi ther"},
                               {"type":"BUTTONS","buttons":[{"type":"QUICK_REPLY","text":"HI there"}]}]}]}]}""";

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void urlsInCarouselCardHeadersAreRejectedWithTheirPaths() throws Exception {
        String payload = MetaTemplateJson.write(json.readValue(CAROUSEL_WITH_URLS, BaseTemplateRequestDto.class));

        TemplateRuleViolationException e = catchThrowableOfType(TemplateRuleViolationException.class,
                () -> MediaHandleRule.check(payload));

        assertThat(e).isNotNull();
        assertThat(e.getViolations()).extracting(Violation::field).containsExactly(
                "template.components[1].cards[0].components[0].example.headerHandle[0]",
                "template.components[1].cards[1].components[0].example.headerHandle[0]");
        assertThat(e.getViolations()).extracting(Violation::code).containsOnly(MediaHandleRule.CODE);
    }

    @Test
    void aUrlInTheTemplateHeaderIsRejected() {
        String payload = """
                {"components":[{"type":"HEADER","format":"IMAGE","example":{"header_handle":["https://cdn.example.com/a.jpg"]}},
                               {"type":"BODY","text":"hi"}]}""";

        assertThat(catchThrowableOfType(TemplateRuleViolationException.class, () -> MediaHandleRule.check(payload))
                .getViolations()).extracting(Violation::field)
                .containsExactly("template.components[0].example.headerHandle[0]");
    }

    @Test
    void metaUploadHandlesPass() throws Exception {
        String payload = MetaTemplateJson.write(json.readValue(
                CAROUSEL_WITH_URLS.replaceAll("http://[^\"]+", "4::aW1hZ2UvanBlZw==:ARb1"),
                BaseTemplateRequestDto.class));

        assertThatCode(() -> MediaHandleRule.check(payload)).doesNotThrowAnyException();
    }
}
