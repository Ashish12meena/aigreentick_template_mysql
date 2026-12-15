package com.apargo.services.template.application.service;

import com.apargo.services.template.application.analytics.AnalyticsWindow;
import com.apargo.services.template.application.dto.TenantScope;
import com.apargo.services.template.application.dto.client.TemplateInsightsAccess;
import com.apargo.services.template.application.port.in.TemplateMetaAnalyticsUseCase;
import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort;
import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort.Click;
import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort.Day;
import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort.Figures;
import com.apargo.services.template.application.port.out.WabaCredentialPort;
import com.apargo.services.template.common.constant.MetaGraph.TemplateAnalytics;
import com.apargo.services.template.common.exception.InvalidRequestException;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateButton;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselButton;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselCard;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselCardComponent;
import com.apargo.services.template.domain.model.WhatsappTemplateComponent;
import com.apargo.services.template.domain.service.TemplateQueryService;
import com.apargo.services.template.infrastructure.config.properties.AnalyticsProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * {@link TemplateMetaAnalyticsUseCase}: one Graph call per template and period, kept for
 * {@code analytics.meta-figures.cache-ttl}. Nothing is stored.
 *
 * <p>The template is read in its own short transaction, so no database connection is held while
 * waba-service and Meta answer. It is read on every request, cached or not: that read is the tenant
 * check.
 */
@Service
public class TemplateMetaAnalyticsService implements TemplateMetaAnalyticsUseCase {

    static final String URL = "URL";
    static final String QUICK_REPLY = "QUICK_REPLY";
    private static final int COST_SCALE = 4;

    private final TemplateQueryService templates;
    private final WabaCredentialPort credentials;
    private final MetaTemplateFiguresPort meta;
    private final TransactionTemplate readOnly;
    private final Clock clock;
    private final Cache<Key, Fetched> cache;

    private record Key(String metaTemplateId, LocalDate from, LocalDate to) {
    }

    private record Fetched(Figures figures, TemplateInsightsAccessView access, Instant at) {
    }

    /** The access without its token: a cache must not hold secrets. */
    private record TemplateInsightsAccessView(Long wabaAccountId, Instant enabledAt, String currency) {
    }

    /** What the report needs from the template, read inside the transaction. */
    record TemplateView(String wabaId, String metaTemplateId, List<Button> buttons) {
    }

    record Button(String text, String type, boolean tracked) {
    }

    @Autowired
    public TemplateMetaAnalyticsService(TemplateQueryService templates, WabaCredentialPort credentials,
                                        MetaTemplateFiguresPort meta, AnalyticsProperties properties,
                                        PlatformTransactionManager transactions) {
        this(templates, credentials, meta, properties, transactions, Clock.systemUTC());
    }

    TemplateMetaAnalyticsService(TemplateQueryService templates, WabaCredentialPort credentials,
                                 MetaTemplateFiguresPort meta, AnalyticsProperties properties,
                                 PlatformTransactionManager transactions, Clock clock) {
        this.templates = templates;
        this.credentials = credentials;
        this.meta = meta;
        this.readOnly = new TransactionTemplate(transactions);
        this.readOnly.setReadOnly(true);
        this.clock = clock;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(properties.getMetaFigures().getCacheTtl())
                .maximumSize(properties.getMetaFigures().getCacheMaxEntries())
                .build();
    }

    @Override
    public MetaReport metaAnalytics(Long templateId, TenantScope tenant, String period, LocalDate from, LocalDate to,
                                    String timezone) {
        Instant now = clock.instant();
        AnalyticsWindow window = AnalyticsWindow.resolve(period, from, to, timezone, now);
        LocalDate today = LocalDate.ofInstant(now, window.zone());
        LocalDate earliest = today.minusDays(LOOKBACK_DAYS - 1L);
        if (window.from().isBefore(earliest)) {
            throw new InvalidRequestException("from: Meta keeps the last %d days; must be %s or later"
                    .formatted(LOOKBACK_DAYS, earliest));
        }
        if (window.to().isAfter(today)) {
            throw new InvalidRequestException("to: is after today (%s)".formatted(today));
        }

        TemplateView template = Objects.requireNonNull(readOnly.execute(
                tx -> view(templates.getByIdAndProject(templateId, tenant.projectId())))); // 404 outside the project
        if (template.metaTemplateId() == null || template.metaTemplateId().isBlank()) {
            return nothing(Availability.NOT_ON_META, null, window, now);
        }

        Key key = new Key(template.metaTemplateId(), window.from(), window.to());
        Fetched fetched = cache.getIfPresent(key);
        if (fetched == null) {
            TemplateInsightsAccess access = credentials.getTemplateInsightsAccess(template.wabaId(), tenant);
            if (access.enabledAt() == null) {
                return nothing(Availability.NOT_ENABLED, access.wabaAccountId(), window, now);
            }
            Figures figures = meta.fetch(template.wabaId(), access.accessToken(), template.metaTemplateId(),
                    window.from(), window.to(), window.zone());
            fetched = new Fetched(figures, new TemplateInsightsAccessView(access.wabaAccountId(), access.enabledAt(),
                    access.currency()), now);
            cache.put(key, fetched);
        }
        return report(fetched, template, window);
    }

    private static MetaReport nothing(Availability why, Long wabaAccountId, AnalyticsWindow window, Instant now) {
        return new MetaReport(why, wabaAccountId, null, window.code(), window.zone().getId(), window.from(),
                window.to(), null, null, List.of(), List.of(), now);
    }

    private static MetaReport report(Fetched fetched, TemplateView template, AnalyticsWindow window) {
        List<Day> days = fetched.figures().days();
        Map<LocalDate, Day> byDate = new LinkedHashMap<>();
        days.forEach(d -> byDate.put(d.date(), d));
        List<Counts> series = new ArrayList<>();
        for (LocalDate d = window.from(); !d.isAfter(window.to()); d = d.plusDays(1)) {
            Day day = byDate.get(d);
            series.add(counts(d, day == null ? List.of() : List.of(day)));
        }
        String zone = fetched.figures().timezone();
        return new MetaReport(Availability.AVAILABLE, fetched.access().wabaAccountId(), fetched.access().enabledAt(),
                window.code(), zone == null ? window.zone().getId() : zone, window.from(), window.to(),
                fetched.access().currency(), counts(null, days), buttons(template.buttons(), days), series,
                fetched.at());
    }

    static Counts counts(LocalDate date, List<Day> days) {
        List<Click> clicks = days.stream().flatMap(d -> d.clicks().stream()).toList();
        Long urlClicks = clicks(clicks, TemplateAnalytics.CLICK_URL);
        Long quickReplies = clicks(clicks, TemplateAnalytics.CLICK_QUICK_REPLY);
        Long delivered = sum(days, Day::delivered);
        BigDecimal spent = days.stream().map(Day::amountSpent).filter(Objects::nonNull)
                .reduce(BigDecimal::add).orElse(null);
        return new Counts(date, sum(days, Day::sent), delivered, sum(days, Day::read),
                urlClicks == null ? quickReplies : quickReplies == null ? urlClicks
                        : Long.valueOf(urlClicks + quickReplies),
                spent, per(spent, delivered), per(spent, urlClicks));
    }

    /**
     * The template's URL and quick-reply buttons by label, in template order, with Meta's clicks for
     * that label; then labels only Meta knows (the template was edited since).
     */
    static List<ButtonClicks> buttons(List<Button> ours, List<Day> days) {
        Map<String, Button> byText = new LinkedHashMap<>();
        for (Button b : ours) {
            byText.merge(b.text(), b, (x, y) -> new Button(x.text(), x.type(), x.tracked() || y.tracked()));
        }
        Map<String, List<Click>> clicks = new LinkedHashMap<>();
        days.forEach(d -> d.clicks().forEach(c -> {
            if (type(c) != null) {
                clicks.computeIfAbsent(c.buttonText().trim(), k -> new ArrayList<>()).add(c);
            }
        }));
        clicks.forEach((text, list) -> byText.putIfAbsent(text, new Button(text, type(list.get(0)), false)));
        return byText.values().stream().map(b -> {
            List<Click> own = clicks.getOrDefault(b.text(), List.of());
            return new ButtonClicks(b.text(), b.type(), b.tracked(),
                    clicks(own, URL.equals(b.type()) ? TemplateAnalytics.CLICK_URL : TemplateAnalytics.CLICK_QUICK_REPLY),
                    clicks(own, TemplateAnalytics.CLICK_URL_UNIQUE));
        }).toList();
    }

    private static String type(Click click) {
        return switch (click.type()) {
            case TemplateAnalytics.CLICK_URL, TemplateAnalytics.CLICK_URL_UNIQUE -> URL;
            case TemplateAnalytics.CLICK_QUICK_REPLY -> QUICK_REPLY;
            default -> null;
        };
    }

    static TemplateView view(WhatsappTemplate t) {
        List<Button> buttons = new ArrayList<>();
        for (WhatsappTemplateComponent component : t.getComponents()) {
            for (WhatsappTemplateButton b : each(component.getButtons())) {
                add(buttons, t, -1, b.getButtonIndex(), b.getButtonType().name(), b.getText());
            }
            for (WhatsappTemplateCarouselCard card : each(component.getCarouselCards())) {
                for (WhatsappTemplateCarouselCardComponent part : each(card.getCardComponents())) {
                    for (WhatsappTemplateCarouselButton b : each(part.getButtons())) {
                        add(buttons, t, card.getCardIndex(), b.getButtonIndex(), b.getButtonType().name(), b.getText());
                    }
                }
            }
        }
        return new TemplateView(t.getWabaId(), t.getMetaTemplateId(), List.copyOf(buttons));
    }

    private static void add(List<Button> buttons, WhatsappTemplate t, int card, int index, String type, String text) {
        // Meta counts clicks on these two types only.
        if (text != null && (URL.equals(type) || QUICK_REPLY.equals(type))) {
            buttons.add(new Button(text.trim(), type, t.getShortLinks().stream().anyMatch(l -> l.isAt(card, index))));
        }
    }

    private static <T> Collection<T> each(Collection<T> items) {
        return items == null ? List.of() : items;
    }

    private static Long clicks(List<Click> clicks, String type) {
        return clicks.stream().filter(c -> type.equals(c.type())).map(Click::count).reduce(Long::sum).orElse(null);
    }

    private static Long sum(List<Day> days, Function<Day, Long> field) {
        return days.stream().map(field).filter(Objects::nonNull).reduce(Long::sum).orElse(null);
    }

    private static BigDecimal per(BigDecimal amount, Long count) {
        return amount == null || count == null || count == 0 ? null
                : amount.divide(BigDecimal.valueOf(count), COST_SCALE, RoundingMode.HALF_UP);
    }
}
