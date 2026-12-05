package com.apargo.services.template.application.validation;

import java.util.ArrayList;
import java.util.List;

import com.apargo.services.template.common.exception.TemplateRuleViolationException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * A media header's {@code header_handle} must be the handle Meta's Resumable
 * Upload API returned ({@code 4:YmFu...:aW1h...:ARb1...}), never a file URL. Meta cannot read
 * a sample from a URL and refuses the template with a vague "invalid media
 * sample" (subcode 2388215) after it has been saved as FAILED.
 *
 * <p>Checked on the JSON body sent to Meta, not the request, so the same check
 * covers create, edit and a draft submit: draft updates skip Meta's rules, and
 * a draft is submitted from its stored body. Library templates are never sent
 * to Meta as they are, so this is not part of {@link TemplateValidationService}.
 */
public final class MediaHandleRule {

    public static final String CODE = "META_MEDIA_HANDLE_NOT_UPLOADED";

    private static final ObjectMapper JSON = new ObjectMapper();

    private MediaHandleRule() {
    }

    /** Throws a 422 naming every header handle that is a URL. */
    public static void check(String metaPayload) {
        List<Violation> violations = new ArrayList<>();
        JsonNode components;
        try {
            components = JSON.readTree(metaPayload).path("components");
        } catch (Exception e) {
            return;   // not ours to judge here; Meta reports a malformed body
        }

        for (int i = 0; i < components.size(); i++) {
            JsonNode component = components.get(i);
            String path = "template.components[" + i + "]";
            checkHandles(component, path, violations);

            JsonNode cards = component.path("cards");
            for (int j = 0; j < cards.size(); j++) {
                JsonNode cardComponents = cards.get(j).path("components");
                for (int k = 0; k < cardComponents.size(); k++) {
                    checkHandles(cardComponents.get(k),
                            path + ".cards[" + j + "].components[" + k + "]", violations);
                }
            }
        }

        if (!violations.isEmpty()) {
            throw new TemplateRuleViolationException(violations);
        }
    }

    private static void checkHandles(JsonNode component, String path, List<Violation> violations) {
        JsonNode handles = component.path("example").path("header_handle");
        for (int h = 0; h < handles.size(); h++) {
            String handle = handles.get(h).asText();
            if (handle.contains("://")) {
                violations.add(Violation.of(path + ".example.headerHandle[" + h + "]", CODE,
                        "headerHandle must be the Meta upload handle, not a file URL. Upload the file "
                                + "with POST /api/v1/templates/media and send the data.mediaUrl it returns "
                                + "(it starts with 4:). Got: " + handle));
            }
        }
    }
}
