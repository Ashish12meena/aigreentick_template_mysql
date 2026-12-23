package com.apargo.services.template.infrastructure.security;

import com.apargo.services.template.infrastructure.config.properties.InternalApiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** The shared key opens the internal surface; the developer API's prefix takes only its own key (doc 114). */
class InternalApiAuthFilterTest {

    private static final String SHARED = "shared-key-shared-key-shared-key-0001";
    private static final String DEVELOPER = "developer-key-developer-key-developer-01";

    private static InternalApiProperties properties(boolean authEnabled, String developerKey) {
        InternalApiProperties properties = new InternalApiProperties();
        properties.setApiKey(SHARED);
        properties.setDeveloperApiKey(developerKey);
        properties.setAuthEnabled(authEnabled);
        return properties;
    }

    /** @return the response status, or 0 when the request was let through */
    private static int call(InternalApiProperties properties, String uri, String key) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        if (key != null) {
            request.addHeader("X-Internal-Api-Key", key);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new InternalApiAuthFilter(properties, new ObjectMapper().findAndRegisterModules()).doFilter(request, response, chain);

        return chain.getRequest() != null ? 0 : response.getStatus();
    }

    @Test
    void theSharedKeyStillOpensTheOtherInternalPaths() throws Exception {
        assertThat(call(properties(true, DEVELOPER), "/internal/v1/templates/12", SHARED)).isZero();
    }

    @Test
    void theDeveloperKeyOpensTheDeveloperPrefix() throws Exception {
        assertThat(call(properties(true, DEVELOPER), "/internal/v1/developer/templates", DEVELOPER)).isZero();
        assertThat(call(properties(true, DEVELOPER), "/internal/v1/developer/templates/12", DEVELOPER)).isZero();
    }

    @Test
    void theSharedKeyDoesNotOpenTheDeveloperPrefix() throws Exception {
        assertThat(call(properties(true, DEVELOPER), "/internal/v1/developer/templates", SHARED)).isEqualTo(401);
    }

    @Test
    void theDeveloperKeyOpensNothingElse() throws Exception {
        assertThat(call(properties(true, DEVELOPER), "/internal/v1/templates/12", DEVELOPER)).isEqualTo(401);
        assertThat(call(properties(true, DEVELOPER), "/internal/v1/template-library", DEVELOPER)).isEqualTo(401);
    }

    @Test
    void withoutADeveloperKeyConfiguredTheDeveloperPrefixIsClosed() throws Exception {
        assertThat(call(properties(true, null), "/internal/v1/developer/templates", SHARED)).isEqualTo(401);
        assertThat(call(properties(true, ""), "/internal/v1/developer/templates", "")).isEqualTo(401);
    }

    @Test
    void aPathThatOnlyStartsWithTheSameLettersIsNotTheDeveloperPrefix() throws Exception {
        assertThat(call(properties(true, DEVELOPER), "/internal/v1/developers-other", SHARED)).isZero();
    }

    @Test
    void withAuthOffEverythingPasses() throws Exception {
        assertThat(call(properties(false, DEVELOPER), "/internal/v1/developer/templates", null)).isZero();
    }
}
