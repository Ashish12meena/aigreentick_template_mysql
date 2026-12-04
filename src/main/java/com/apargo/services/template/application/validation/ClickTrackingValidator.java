package com.apargo.services.template.application.validation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.apargo.services.template.api.request.BaseTemplateRequestDto;
import com.apargo.services.template.api.request.TemplateShortLinkRequestDto;
import com.apargo.services.template.api.request.WhatsappTemplateCarouseCardComponentRequestDto;
import com.apargo.services.template.api.request.WhatsappTemplateCarouselButtonRequestDto;
import com.apargo.services.template.api.request.WhatsappTemplateCarouselCardRequestDto;
import com.apargo.services.template.api.request.WhatsappTemplateButtonRequestDto;
import com.apargo.services.template.api.request.WhatsappTemplateComponentRequestDto;
import com.apargo.services.template.api.request.WhatsappTemplateVariablesRequestDto;
import com.apargo.services.template.application.validation.support.ProductCarousels;
import com.apargo.services.template.common.exception.TemplateRuleViolationException;
import com.apargo.services.template.domain.enums.ButtonType;
import com.apargo.services.template.domain.enums.CardComponentType;
import com.apargo.services.template.domain.enums.ComponentType;
import com.apargo.services.template.domain.enums.VariableComponentType;
import com.apargo.services.template.infrastructure.config.properties.ClickTrackingProperties;

import lombok.RequiredArgsConstructor;

/**
 * Rules for {@code shortLinks[]} on a create or draft update (doc 84 §4.2).
 *
 * <p>Separate from {@link TemplateValidationService} because it needs the variables and the short
 * links as well as the template, and the short-link base from configuration. Like that service it
 * collects every violation and throws once.
 *
 * <h2>How a button is found</h2>
 * The same way the mapper stores it: a button's index is its {@code index} field when given, else
 * its position in the list; a card's index is its position among the carousel's cards. So
 * {@code (cardIndex, buttonIndex)} here names the same row {@code whatsapp_template_buttons} /
 * {@code whatsapp_template_carousel_buttons} will hold.
 */
@Component
@RequiredArgsConstructor
public class ClickTrackingValidator {

    /** Prefix of a tracked button's variable label; the button position follows. */
    public static final String LABEL_PREFIX = "tracking_value_";

    private final ClickTrackingProperties properties;

    /**
     * @throws TemplateRuleViolationException listing every broken rule
     */
    public void validate(BaseTemplateRequestDto template,
                         List<WhatsappTemplateVariablesRequestDto> variables,
                         List<TemplateShortLinkRequestDto> shortLinks) {
        List<Violation> violations = new ArrayList<>();
        validate(template, variables, shortLinks, violations);
        if (!violations.isEmpty()) {
            throw new TemplateRuleViolationException(violations);
        }
    }

    void validate(BaseTemplateRequestDto template,
                  List<WhatsappTemplateVariablesRequestDto> variables,
                  List<TemplateShortLinkRequestDto> shortLinks,
                  List<Violation> violations) {

        if (shortLinks == null || shortLinks.isEmpty() || template == null) {
            return;
        }
        Set<String> slots = new HashSet<>();
        Set<String> linkIds = new HashSet<>();

        for (int i = 0; i < shortLinks.size(); i++) {
            TemplateShortLinkRequestDto link = shortLinks.get(i);
            if (link == null || link.getButtonIndex() == null) {
                continue; // Bean Validation already reported it
            }
            String field = "shortLinks[" + i + "]";
            int card = link.card();
            int button = link.getButtonIndex();

            if (!slots.add(card + ":" + button)) {
                violations.add(Violation.of(field, "CLICK_LINK_DUPLICATE",
                        "Two shortLinks entries point at the same button"));
            }
            if (link.getShortLinkId() != null && !linkIds.add(link.getShortLinkId().toLowerCase())) {
                violations.add(Violation.of(field + ".shortLinkId", "CLICK_LINK_DUPLICATE",
                        "The same short link is used on two buttons"));
            }

            Target target = find(template, card, button);
            if (target.productCarousel()) {
                violations.add(Violation.of(field, "CLICK_LINK_PRODUCT_CAROUSEL",
                        "Click tracking is not available on product card carousels"));
                continue;
            }
            if (target.type() != ButtonType.URL) {
                violations.add(Violation.of(field, "CLICK_LINK_NOT_URL_BUTTON",
                        card < 0
                                ? "shortLinks points at button " + button + ", which is not a URL button"
                                : "shortLinks points at button " + button + " of card " + card
                                        + ", which is not a URL button"));
                continue;
            }
            if (link.getShortCode() != null && !urlMatches(target.url(), link.getShortCode())) {
                violations.add(Violation.of(field + ".shortCode", "CLICK_LINK_URL_MISMATCH",
                        "The button url must be " + expectedUrl(link.getShortCode())));
            }
            checkVariable(variables, card, button, field, violations);
        }
    }

    /** The label a tracked button's variable must carry, so campaigns key its value per button. */
    public static String labelFor(int card, int button) {
        return card < 0 ? LABEL_PREFIX + button : LABEL_PREFIX + "c" + card + "_" + button;
    }

    private void checkVariable(List<WhatsappTemplateVariablesRequestDto> variables, int card, int button,
                               String field, List<Violation> violations) {
        if (variables == null) {
            return;
        }
        for (WhatsappTemplateVariablesRequestDto v : variables) {
            if (v == null || v.getComponentType() != VariableComponentType.BUTTON) {
                continue;
            }
            int vCard = v.getCardIndex() == null ? -1 : v.getCardIndex();
            int vButton = v.getButtonIndex() == null ? -1 : v.getButtonIndex();
            if (vCard != card || vButton != button) {
                continue;
            }
            String expected = labelFor(card, button);
            if (!expected.equals(v.getLabel())) {
                violations.add(Violation.of(field, "CLICK_LINK_LABEL",
                        "The tracked button's variable label must be '" + expected + "'"));
            }
            String sample = v.getLabelValue();
            if (sample != null && (sample.contains("?") || sample.contains("#"))) {
                violations.add(Violation.of(field, "CLICK_LINK_LABEL_VALUE",
                        "The tracked button's sample value must not contain '?' or '#'; "
                                + "the sender adds the query string"));
            }
        }
    }

    private boolean urlMatches(String url, String shortCode) {
        if (url == null) {
            return false;
        }
        String base = properties.normalizedBase();
        String path = "/s/" + shortCode + "/{{1}}";
        return base.isEmpty() ? url.endsWith(path) : url.equals(base + path);
    }

    private String expectedUrl(String shortCode) {
        String base = properties.normalizedBase();
        return (base.isEmpty() ? "<short-link base>" : base) + "/s/" + shortCode + "/{{1}}";
    }

    // ── Finding the button ──────────────────────────────────────────────────

    private record Target(ButtonType type, String url, boolean productCarousel) {
        static final Target NONE = new Target(null, null, false);
    }

    private Target find(BaseTemplateRequestDto template, int card, int button) {
        if (template.getComponents() == null) {
            return Target.NONE;
        }
        for (WhatsappTemplateComponentRequestDto c : template.getComponents()) {
            if (c == null) {
                continue;
            }
            if (card < 0 && c.getType() == ComponentType.BUTTONS) {
                return topLevel(c.getButtons(), button);
            }
            if (card >= 0 && c.getType() == ComponentType.CAROUSEL) {
                if (ProductCarousels.isProductCarousel(c)) {
                    return new Target(null, null, true);
                }
                return onCard(c.getCards(), card, button);
            }
        }
        return Target.NONE;
    }

    private Target topLevel(List<WhatsappTemplateButtonRequestDto> buttons, int button) {
        if (buttons == null) {
            return Target.NONE;
        }
        for (int i = 0; i < buttons.size(); i++) {
            WhatsappTemplateButtonRequestDto b = buttons.get(i);
            if (b != null && indexOf(b.getIndex(), i) == button) {
                return new Target(b.getType(), b.getUrl(), false);
            }
        }
        return Target.NONE;
    }

    private Target onCard(List<WhatsappTemplateCarouselCardRequestDto> cards, int card, int button) {
        if (cards == null || card >= cards.size() || cards.get(card) == null
                || cards.get(card).getComponents() == null) {
            return Target.NONE;
        }
        for (WhatsappTemplateCarouseCardComponentRequestDto cc : cards.get(card).getComponents()) {
            if (cc == null || cc.getType() != CardComponentType.BUTTONS || cc.getButtons() == null) {
                continue;
            }
            List<WhatsappTemplateCarouselButtonRequestDto> buttons = cc.getButtons();
            for (int i = 0; i < buttons.size(); i++) {
                WhatsappTemplateCarouselButtonRequestDto b = buttons.get(i);
                if (b != null && indexOf(b.getIndex(), i) == button) {
                    return new Target(b.getType(), b.getUrl(), false);
                }
            }
        }
        return Target.NONE;
    }

    private static int indexOf(Integer declared, int position) {
        return declared != null ? declared : position;
    }
}
