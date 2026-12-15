package com.apargo.services.template.infrastructure.client.facebook;

import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort;
import com.apargo.services.template.common.constant.MetaGraph;
import com.apargo.services.template.common.constant.MetaGraph.TemplateAnalytics;
import com.apargo.services.template.common.exception.ExternalServiceException;
import com.apargo.services.template.infrastructure.config.WebClientConfig;
import com.apargo.services.template.infrastructure.config.properties.FacebookClientProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URI;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * {@code GET /{waba-id}/template_analytics} on Meta Graph, with the WABA's Meta token for every
 * provider, as template sync does: a BSP supplies the credit line, not the Graph access.
 *
 * <p>Days are asked and answered in the WABA's time zone ({@code use_waba_timezone}), which is the
 * one WhatsApp Manager shows. Meta documents no paging parameter for this edge; {@code after} is
 * followed only when Meta itself says there is a next page.
 */
@Slf4j
@Component
public class MetaTemplateFiguresAdapter implements MetaTemplateFiguresPort {

    /** 90 daily points of one template fit on one page; this only bounds a runaway cursor. */
    static final int MAX_PAGES = 10;

    private static final ObjectMapper ERROR_PARSER = new ObjectMapper();

    private final WebClient webClient;
    private final FacebookClientProperties properties;

    public MetaTemplateFiguresAdapter(@Qualifier(WebClientConfig.FACEBOOK_WEB_CLIENT) WebClient webClient,
                                      FacebookClientProperties properties) {
        this.webClient = webClient;
        this.properties = properties;
    }

    @Override
    public Figures fetch(String wabaId, String accessToken, String metaTemplateId, LocalDate from, LocalDate to,
                         ZoneId fallbackZone) {
        String timezone = null;
        TreeMap<LocalDate, Day> days = new TreeMap<>();
        String after = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            JsonNode body = get(uri(wabaId, metaTemplateId, from, to, after), wabaId, metaTemplateId, accessToken);
            for (JsonNode group : body.path(MetaGraph.Fields.DATA)) {
                for (JsonNode point : group.path(TemplateAnalytics.DATA_POINTS)) {
                    String named = timezone(point, group, body);
                    timezone = named == null ? timezone : named;
                    LocalDate date = date(point.path(TemplateAnalytics.START), zone(named, fallbackZone));
                    if (date != null && !date.isBefore(from) && !date.isAfter(to)) {
                        days.merge(date, day(date, point), MetaTemplateFiguresAdapter::add);
                    }
                }
            }
            after = next(body);
            if (after == null) {
                break;
            }
        }
        return new Figures(timezone, List.copyOf(days.values()));
    }

    private URI uri(String wabaId, String metaTemplateId, LocalDate from, LocalDate to, String after) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(properties.getBaseUrl())
                .pathSegment(properties.getApiVersion(), wabaId, MetaGraph.Paths.TEMPLATE_ANALYTICS)
                .queryParam(TemplateAnalytics.START, from)
                .queryParam(TemplateAnalytics.END, to)
                .queryParam(TemplateAnalytics.GRANULARITY, TemplateAnalytics.GRANULARITY_DAILY)
                .queryParam(TemplateAnalytics.METRIC_TYPES, TemplateAnalytics.METRICS)
                .queryParam(TemplateAnalytics.TEMPLATE_IDS, "[" + metaTemplateId + "]")
                .queryParam(TemplateAnalytics.USE_WABA_TIMEZONE, true);
        if (after != null) {
            uri.queryParam(MetaGraph.Params.AFTER, after);
        }
        return uri.encode().build().toUri();
    }

    private JsonNode get(URI uri, String wabaId, String metaTemplateId, String accessToken) {
        try {
            JsonNode body = webClient.get().uri(uri)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();
            if (body == null) {
                throw new ExternalServiceException("Meta sent an empty answer for the template's figures");
            }
            return body;
        } catch (WebClientResponseException e) {
            log.warn("Meta template_analytics failed wabaId={} metaTemplateId={} status={} body={}", wabaId,
                    metaTemplateId, e.getStatusCode().value(), e.getResponseBodyAsString());
            throw new ExternalServiceException("Meta did not give the template's figures: "
                    + reason(e.getResponseBodyAsString(), e.getStatusCode().value()), e);
        } catch (ExternalServiceException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ExternalServiceException("No answer from Meta for the template's figures", e);
        }
    }

    /** Meta's own words, the user-facing ones first. */
    private static String reason(String body, int status) {
        try {
            JsonNode error = ERROR_PARSER.readTree(body).path(MetaGraph.Fields.ERROR);
            for (String field : List.of(MetaGraph.Fields.ERROR_USER_MSG, MetaGraph.Fields.MESSAGE)) {
                String text = error.path(field).asText("");
                if (!text.isBlank()) {
                    return text;
                }
            }
        } catch (Exception unparseable) {
            // fall through to the status
        }
        return "HTTP " + status;
    }

    private static String next(JsonNode body) {
        JsonNode paging = body.path(MetaGraph.Fields.PAGING);
        if (paging.path(MetaGraph.Fields.NEXT).asText("").isBlank()) {
            return null;
        }
        String after = paging.path(MetaGraph.Fields.CURSORS).path(MetaGraph.Fields.AFTER).asText("");
        return after.isBlank() ? null : after;
    }

    private static String timezone(JsonNode... levels) {
        for (JsonNode level : levels) {
            String name = level.path(TemplateAnalytics.WABA_TIMEZONE).asText("");
            if (!name.isBlank()) {
                return name;
            }
        }
        return null;
    }

    private static ZoneId zone(String name, ZoneId fallback) {
        try {
            return name == null ? fallback : ZoneId.of(name);
        } catch (DateTimeException e) {
            return fallback;
        }
    }

    /** {@code start}: epoch seconds, or a date string when asked in the WABA's zone. */
    private static LocalDate date(JsonNode start, ZoneId zone) {
        String text = start.asText("");
        try {
            return text.matches("\\d+")
                    ? LocalDate.ofInstant(Instant.ofEpochSecond(Long.parseLong(text)), zone)
                    : LocalDate.parse(text.substring(0, 10));
        } catch (RuntimeException e) {
            log.warn("Meta template_analytics point with an unreadable start '{}' skipped", text);
            return null;
        }
    }

    private static Day day(LocalDate date, JsonNode point) {
        List<Click> clicks = new ArrayList<>();
        for (JsonNode click : point.path(TemplateAnalytics.CLICKED)) {
            clicks.add(new Click(click.path(TemplateAnalytics.TYPE).asText(""),
                    click.path(TemplateAnalytics.BUTTON_CONTENT).asText(""),
                    click.path(TemplateAnalytics.COUNT).asLong(0)));
        }
        BigDecimal spent = null;
        for (JsonNode cost : point.path(TemplateAnalytics.COST)) {
            if (TemplateAnalytics.COST_AMOUNT_SPENT.equals(cost.path(TemplateAnalytics.TYPE).asText())
                    && cost.path(TemplateAnalytics.VALUE).isNumber()) {
                spent = cost.path(TemplateAnalytics.VALUE).decimalValue();
            }
        }
        return new Day(date, number(point, TemplateAnalytics.SENT), number(point, TemplateAnalytics.DELIVERED),
                number(point, TemplateAnalytics.READ), clicks, spent);
    }

    private static Long number(JsonNode point, String field) {
        JsonNode value = point.path(field);
        return value.isNumber() ? value.asLong() : null;
    }

    /** Two points for one day (one per product type): added up. */
    private static Day add(Day a, Day b) {
        List<Click> clicks = new ArrayList<>(a.clicks());
        clicks.addAll(b.clicks());
        return new Day(a.date(), add(a.sent(), b.sent()), add(a.delivered(), b.delivered()), add(a.read(), b.read()),
                clicks, a.amountSpent() == null ? b.amountSpent()
                : b.amountSpent() == null ? a.amountSpent() : a.amountSpent().add(b.amountSpent()));
    }

    private static Long add(Long a, Long b) {
        return a == null ? b : b == null ? a : Long.valueOf(a + b);
    }
}
