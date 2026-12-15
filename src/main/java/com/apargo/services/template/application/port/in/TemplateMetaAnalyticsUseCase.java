package com.apargo.services.template.application.port.in;

import com.apargo.services.template.application.dto.TenantScope;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Meta's own figures for one template: clicks per button and cost (doc 98 task 5.2). */
public interface TemplateMetaAnalyticsUseCase {

    /** Meta keeps this many days, today included. */
    int LOOKBACK_DAYS = 90;

    /** @param timezone IANA zone that decides which day is today; UTC when null */
    MetaReport metaAnalytics(Long templateId, TenantScope tenant, String period, LocalDate from, LocalDate to,
                             String timezone);

    enum Availability {
        /** Meta was asked; the figures are its answer. */
        AVAILABLE,
        /** Insights are not switched on for the WABA. */
        NOT_ENABLED,
        /** The template was never accepted by Meta, so Meta has no figures. */
        NOT_ON_META
    }

    /**
     * @param wabaAccountId waba-service's id of the WABA, for the opt-in call; null for NOT_ON_META
     * @param timezone      zone of the days: the WABA's at Meta, or the requested one when Meta named none
     * @param currency      currency of every amount; null when not known
     * @param totals        null unless AVAILABLE
     * @param series        every day of the period; empty unless AVAILABLE
     */
    record MetaReport(Availability availability, Long wabaAccountId, Instant enabledAt, String period,
                      String timezone, LocalDate from, LocalDate to, String currency, Counts totals,
                      List<ButtonClicks> buttons, List<Counts> series, Instant asOf) {
    }

    /**
     * A day or the whole period. Null = Meta reported nothing, never "zero".
     *
     * @param date                   null on totals
     * @param clicks                 URL and quick-reply taps
     * @param costPerDelivered       amountSpent ÷ delivered
     * @param costPerUrlButtonClick  amountSpent ÷ URL button taps
     */
    record Counts(LocalDate date, Long sent, Long delivered, Long read, Long clicks, BigDecimal amountSpent,
                  BigDecimal costPerDelivered, BigDecimal costPerUrlButtonClick) {
    }

    /**
     * Taps on one button label. Meta reports by label, so buttons sharing one (carousel cards) are
     * one entry.
     *
     * @param type              URL or QUICK_REPLY
     * @param tracked           one of our short links is on it
     * @param clicks            null when Meta reported none for this label
     * @param dailyUniqueClicks each day's different people, added up; URL buttons only
     */
    record ButtonClicks(String text, String type, boolean tracked, Long clicks, Long dailyUniqueClicks) {
    }
}
