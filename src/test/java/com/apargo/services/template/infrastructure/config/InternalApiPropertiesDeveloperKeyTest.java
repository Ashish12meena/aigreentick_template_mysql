package com.apargo.services.template.infrastructure.config;

import com.apargo.services.template.infrastructure.config.properties.InternalApiProperties;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** The developer key must be long enough and must not be the shared key (doc 114). */
class InternalApiPropertiesDeveloperKeyTest {

    private static final String SHARED = "shared-key-shared-key-shared-key-0001";

    private static Throwable validate(String developerKey) throws Exception {
        InternalApiProperties properties = new InternalApiProperties();
        properties.setApiKey(SHARED);
        properties.setDeveloperApiKey(developerKey);
        Method validate = InternalApiProperties.class.getDeclaredMethod("validate");
        validate.setAccessible(true);
        try {
            validate.invoke(properties);
            return null;
        } catch (java.lang.reflect.InvocationTargetException e) {
            return e.getCause();
        }
    }

    @Test
    void noDeveloperKeyIsAllowed() {
        assertThatCode(() -> assertThat(validate(null)).isNull()).doesNotThrowAnyException();
    }

    @Test
    void aShortDeveloperKeyStopsTheStart() throws Exception {
        assertThat(validate("short")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("developer-api-key must be at least 32");
    }

    @Test
    void theSharedKeyCannotBeTheDeveloperKey() throws Exception {
        assertThat(validate(SHARED)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must differ");
    }
}
