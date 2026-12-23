package com.apargo.services.template.domain.model;

import com.apargo.services.template.domain.enums.ComponentFormat;
import com.apargo.services.template.domain.enums.ComponentType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link WhatsappTemplate#needsInput()}: messaging's acknowledgement rule (variables, a media
 * header, a carousel), read for every row of the template list.
 */
class WhatsappTemplateNeedsInputTest {

    private static WhatsappTemplate template(ComponentType type, ComponentFormat format) {
        WhatsappTemplate template = new WhatsappTemplate();
        WhatsappTemplateComponent body = new WhatsappTemplateComponent();
        body.setComponentType(ComponentType.BODY);
        template.addComponent(body);
        if (type != null) {
            WhatsappTemplateComponent c = new WhatsappTemplateComponent();
            c.setComponentType(type);
            c.setFormat(format);
            template.addComponent(c);
        }
        return template;
    }

    @Test
    void aPlainTextTemplateNeedsNothing() {
        WhatsappTemplate t = template(ComponentType.FOOTER, null);

        assertThat(t.hasVariables()).isFalse();
        assertThat(t.needsInput()).isFalse();
    }

    @Test
    void aVariableNeedsInput() {
        WhatsappTemplate t = template(null, null);
        t.addVariable(new WhatsappTemplateVariable());

        assertThat(t.hasVariables()).isTrue();
        assertThat(t.needsInput()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = ComponentFormat.class, names = {"IMAGE", "VIDEO", "DOCUMENT", "LOCATION"})
    void aMediaOrLocationHeaderNeedsInput(ComponentFormat format) {
        WhatsappTemplate t = template(ComponentType.HEADER, format);

        assertThat(t.hasVariables()).isFalse();
        assertThat(t.needsInput()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = ComponentFormat.class, names = {"TEXT", "PRODUCT"})
    void aTextOrProductHeaderNeedsNothing(ComponentFormat format) {
        assertThat(template(ComponentType.HEADER, format).needsInput()).isFalse();
    }

    @Test
    void aCarouselNeedsInput() {
        assertThat(template(ComponentType.CAROUSEL, null).needsInput()).isTrue();
    }
}
