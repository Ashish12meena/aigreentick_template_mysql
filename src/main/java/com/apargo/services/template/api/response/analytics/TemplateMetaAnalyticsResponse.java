package com.apargo.services.template.api.response.analytics;

import com.apargo.services.template.application.port.in.TemplateMetaAnalyticsUseCase.Availability;
import com.apargo.services.template.application.port.in.TemplateMetaAnalyticsUseCase.ButtonClicks;
import com.apargo.services.template.application.port.in.TemplateMetaAnalyticsUseCase.Counts;
import com.apargo.services.template.application.port.in.TemplateMetaAnalyticsUseCase.MetaReport;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** {@code GET /api/v1/templates/{templateId}/meta-analytics} (doc 98 task 5.2). */
@Schema(description = "Meta's own figures for a template. A field Meta reported nothing for is absent, never 0")
public record TemplateMetaAnalyticsResponse(
        @Schema(description = "AVAILABLE; NOT_ENABLED: insights are not switched on for the WABA; NOT_ON_META: "
                + "the template was never accepted by Meta") Availability availability,
        @Schema(description = "The id POST /api/v1/waba-accounts/{id}/template-insights takes", example = "42")
        Long wabaAccountId,
        @Schema(description = "When insights were switched on, UTC") Instant insightsEnabledAt,
        @Schema(description = "TODAY, 7D, 30D, 90D or CUSTOM", example = "30D") String period,
        @Schema(description = "Zone of the days: the WABA's at Meta", example = "Asia/Kolkata") String timezone,
        LocalDate from,
        LocalDate to,
        @Schema(description = "Currency of every amount", example = "INR") String currency,
        @Schema(description = "The whole period; absent unless AVAILABLE") Counts totals,
        @Schema(description = "URL and quick-reply buttons, one entry per label") List<ButtonClicks> buttons,
        @Schema(description = "Every day of the period; empty unless AVAILABLE") List<Counts> series,
        @Schema(description = "When Meta was asked; up to an hour ago") Instant asOf) {

    public static TemplateMetaAnalyticsResponse of(MetaReport r) {
        return new TemplateMetaAnalyticsResponse(r.availability(), r.wabaAccountId(), r.enabledAt(), r.period(),
                r.timezone(), r.from(), r.to(), r.currency(), r.totals(), r.buttons(), r.series(), r.asOf());
    }
}
