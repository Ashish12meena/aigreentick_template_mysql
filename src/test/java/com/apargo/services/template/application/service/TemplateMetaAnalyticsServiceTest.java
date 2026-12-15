package com.apargo.services.template.application.service;

import com.apargo.services.template.application.dto.TenantScope;
import com.apargo.services.template.application.dto.client.TemplateInsightsAccess;
import com.apargo.services.template.application.port.in.TemplateMetaAnalyticsUseCase.Availability;
import com.apargo.services.template.application.port.in.TemplateMetaAnalyticsUseCase.ButtonClicks;
import com.apargo.services.template.application.port.in.TemplateMetaAnalyticsUseCase.Counts;
import com.apargo.services.template.application.port.in.TemplateMetaAnalyticsUseCase.MetaReport;
import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort;
import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort.Click;
import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort.Day;
import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort.Figures;
import com.apargo.services.template.application.port.out.WabaCredentialPort;
import com.apargo.services.template.common.error.ErrorCode;
import com.apargo.services.template.common.exception.ExternalServiceException;
import com.apargo.services.template.common.exception.InvalidRequestException;
import com.apargo.services.template.common.exception.ResourceNotFoundException;
import com.apargo.services.template.domain.enums.ButtonType;
import com.apargo.services.template.domain.enums.CarouselButtonType;
import com.apargo.services.template.domain.model.WhatsappTemplate;
import com.apargo.services.template.domain.model.WhatsappTemplateButton;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselButton;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselCard;
import com.apargo.services.template.domain.model.WhatsappTemplateCarouselCardComponent;
import com.apargo.services.template.domain.model.WhatsappTemplateComponent;
import com.apargo.services.template.domain.model.WhatsappTemplateShortLink;
import com.apargo.services.template.domain.service.TemplateQueryService;
import com.apargo.services.template.infrastructure.config.properties.AnalyticsProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TemplateMetaAnalyticsServiceTest {

    private static final long TEMPLATE = 11L;
    private static final TenantScope TENANT = new TenantScope(5L, 798L);
    private static final Instant NOW = Instant.parse("2026-12-15T12:00:00Z");
    private static final Instant ENABLED = Instant.parse("2026-12-01T00:00:00Z");
    private static final LocalDate D13 = LocalDate.parse("2026-12-13");
    private static final LocalDate D14 = LocalDate.parse("2026-12-14");

    private final TemplateQueryService templates = mock(TemplateQueryService.class);
    private final WabaCredentialPort credentials = mock(WabaCredentialPort.class);
    private final MetaTemplateFiguresPort meta = mock(MetaTemplateFiguresPort.class);
    private final TemplateMetaAnalyticsService service = new TemplateMetaAnalyticsService(templates, credentials, meta,
            new AnalyticsProperties(), mock(PlatformTransactionManager.class), Clock.fixed(NOW, ZoneOffset.UTC));
    private final WhatsappTemplate template = new WhatsappTemplate();

    @BeforeEach
    void enabledWaba() {
        template.setWabaId("100200300");
        template.setMetaTemplateId("777");
        when(templates.getByIdAndProject(TEMPLATE, 798L)).thenReturn(template);
        when(credentials.getTemplateInsightsAccess("100200300", TENANT))
                .thenReturn(new TemplateInsightsAccess(42L, "token", ENABLED, "INR"));
    }

    private void metaAnswers(Day... days) {
        when(meta.fetch(any(), any(), any(), any(), any(), any()))
                .thenReturn(new Figures("Asia/Kolkata", List.of(days)));
    }

    private MetaReport report(String period) {
        return service.metaAnalytics(TEMPLATE, TENANT, period, null, null, null);
    }

    @Test
    void addsUpDaysAndLeavesUnreportedDaysNull() {
        metaAnswers(new Day(D13, 10L, 8L, 4L, List.of(new Click("url_button", "Shop", 4),
                        new Click("unique_url_button", "Shop", 3), new Click("quick_reply_button", "Stop", 1)),
                        new BigDecimal("1.20")),
                new Day(D14, 2L, 2L, null, List.of(new Click("url_button", "Shop", 1)), new BigDecimal("0.30")));

        MetaReport r = report("7D");

        assertThat(r.availability()).isEqualTo(Availability.AVAILABLE);
        assertThat(r.wabaAccountId()).isEqualTo(42L);
        assertThat(r.enabledAt()).isEqualTo(ENABLED);
        assertThat(r.timezone()).isEqualTo("Asia/Kolkata");
        assertThat(r.currency()).isEqualTo("INR");
        assertThat(r.totals()).isEqualTo(new Counts(null, 12L, 10L, 4L, 6L, new BigDecimal("1.50"),
                new BigDecimal("0.1500"), new BigDecimal("0.3000")));
        assertThat(r.series()).hasSize(7);
        assertThat(r.series().get(0))
                .isEqualTo(new Counts(LocalDate.parse("2026-12-09"), null, null, null, null, null, null, null));
        assertThat(r.series().get(4).date()).isEqualTo(D13);
        assertThat(r.series().get(4).clicks()).isEqualTo(5);
    }

    @Test
    void costIsNullWhenMetaLeavesItOutAsForCreditLineWabas() {
        metaAnswers(new Day(D13, 10L, 8L, 4L, List.of(), null));

        Counts totals = report("7D").totals();

        assertThat(totals.delivered()).isEqualTo(8);
        assertThat(totals.amountSpent()).isNull();
        assertThat(totals.costPerDelivered()).isNull();
        assertThat(totals.clicks()).isNull();
    }

    @Test
    void matchesClicksToButtonsByLabelAndMarksTrackedOnes() {
        WhatsappTemplateComponent component = new WhatsappTemplateComponent();
        component.setButtons(List.of(button(ButtonType.URL, "Shop", 0), button(ButtonType.URL, "Site", 1),
                button(ButtonType.QUICK_REPLY, "Stop", 2), button(ButtonType.PHONE_NUMBER, "Call", 3)));
        component.setCarouselCards(List.of(card(0, "View"), card(1, "View")));
        template.addComponent(component);
        template.addShortLink(WhatsappTemplateShortLink.builder().cardIndex(-1).buttonIndex(0).build());
        template.addShortLink(WhatsappTemplateShortLink.builder().cardIndex(1).buttonIndex(0).build());
        metaAnswers(new Day(D13, 9L, 9L, 9L, List.of(new Click("url_button", "Shop", 4),
                        new Click("unique_url_button", "Shop", 3), new Click("url_button", "View", 2),
                        new Click("quick_reply_button", "Stop", 1), new Click("quick_reply_button", "Old label", 5),
                        new Click("some_new_type", "Other", 5)), null),
                new Day(D14, 1L, 1L, 1L, List.of(new Click("url_button", "Shop", 1),
                        new Click("unique_url_button", "Shop", 1)), null));

        assertThat(report("7D").buttons()).containsExactly(
                new ButtonClicks("Shop", "URL", true, 5L, 4L),
                new ButtonClicks("Site", "URL", false, null, null),
                new ButtonClicks("Stop", "QUICK_REPLY", false, 1L, null),
                new ButtonClicks("View", "URL", true, 2L, null),
                new ButtonClicks("Old label", "QUICK_REPLY", false, 5L, null));
    }

    @Test
    void notSwitchedOnAnswersWhyWithoutCallingMetaAndIsNotCached() {
        when(credentials.getTemplateInsightsAccess(any(), any()))
                .thenReturn(new TemplateInsightsAccess(42L, "token", null, "INR"));

        MetaReport r = report(null);

        assertThat(r.availability()).isEqualTo(Availability.NOT_ENABLED);
        assertThat(r.wabaAccountId()).isEqualTo(42L);
        assertThat(r.totals()).isNull();
        assertThat(r.series()).isEmpty();
        verifyNoInteractions(meta);

        when(credentials.getTemplateInsightsAccess(any(), any()))
                .thenReturn(new TemplateInsightsAccess(42L, "token", ENABLED, "INR"));
        metaAnswers();
        assertThat(report(null).availability()).as("right after the opt-in").isEqualTo(Availability.AVAILABLE);
    }

    @Test
    void aTemplateMetaNeverAcceptedHasNoFigures() {
        template.setMetaTemplateId(null);

        assertThat(report(null).availability()).isEqualTo(Availability.NOT_ON_META);
        verifyNoInteractions(meta, credentials);
    }

    @Test
    void asksMetaOncePerPeriodButChecksTheTenantEveryTime() {
        metaAnswers();
        report("7D");
        report("7D");
        verify(meta, times(1)).fetch(any(), any(), any(), any(), any(), any());
        report("30D");
        verify(meta, times(2)).fetch(any(), any(), any(), any(), any(), any());

        TenantScope other = new TenantScope(5L, 799L);
        when(templates.getByIdAndProject(TEMPLATE, 799L)).thenThrow(
                new ResourceNotFoundException(ErrorCode.TEMPLATE_NOT_FOUND, "Template", "id", TEMPLATE));
        assertThatThrownBy(() -> service.metaAnalytics(TEMPLATE, other, "7D", null, null, null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aFailureIsNotCached() {
        when(meta.fetch(any(), any(), any(), any(), any(), any()))
                .thenThrow(new ExternalServiceException("down")).thenReturn(new Figures(null, List.of()));

        assertThatThrownBy(() -> report("7D")).isInstanceOf(ExternalServiceException.class);
        assertThat(report("7D").timezone()).as("Meta named no zone").isEqualTo("UTC");
    }

    @Test
    void onlyTheLast90Days() {
        metaAnswers();
        assertThat(report("90D").from()).isEqualTo(LocalDate.parse("2026-09-17"));

        assertThatThrownBy(() -> service.metaAnalytics(TEMPLATE, TENANT, null, LocalDate.parse("2026-09-16"), D14, null))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("from: Meta keeps the last 90 days; must be 2026-09-17 or later");
        assertThatThrownBy(() -> service.metaAnalytics(TEMPLATE, TENANT, null, D14, LocalDate.parse("2026-12-16"), null))
                .isInstanceOf(InvalidRequestException.class).hasMessage("to: is after today (2026-12-15)");
    }

    private static WhatsappTemplateButton button(ButtonType type, String text, int index) {
        WhatsappTemplateButton b = new WhatsappTemplateButton();
        b.setButtonType(type);
        b.setText(text);
        b.setButtonIndex(index);
        return b;
    }

    private static WhatsappTemplateCarouselCard card(int index, String label) {
        WhatsappTemplateCarouselButton b = new WhatsappTemplateCarouselButton();
        b.setButtonType(CarouselButtonType.URL);
        b.setText(label);
        b.setButtonIndex(0);
        WhatsappTemplateCarouselCardComponent part = new WhatsappTemplateCarouselCardComponent();
        part.setButtons(List.of(b));
        WhatsappTemplateCarouselCard card = new WhatsappTemplateCarouselCard();
        card.setCardIndex(index);
        card.setCardComponents(List.of(part));
        return card;
    }
}
