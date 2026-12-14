package com.apargo.services.template.application.analytics;

import com.apargo.services.template.common.exception.InvalidRequestException;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * The days an analytics read covers (doc 98 §4), the same rules and messages as messaging's
 * {@code ReportWindow} and waba's {@code AnalyticsWindow}: {@code TODAY}, {@code 7D}, {@code 30D} (default) or {@code 90D}, or a custom
 * {@code from}–{@code to} of at most {@value #MAX_DAYS} days, both ends inclusive, in {@code zone}.
 *
 * <p>The zone comes from the frontend ({@code timezone}, doc 98 D2): the project's time zone from
 * messaging settings. It defaults to UTC and is echoed back.
 *
 * @param code {@code TODAY}, {@code 7D}, {@code 30D}, {@code 90D} or {@code CUSTOM}
 */
public record AnalyticsWindow(String code, ZoneId zone, LocalDate from, LocalDate to) {

    public static final int MAX_DAYS = 92;

    /** Number of days, both ends included. */
    public long days() {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    /** The same number of days just before {@code from}. */
    public LocalDate previousFrom() {
        return from.minusDays(days());
    }

    public LocalDate previousTo() {
        return from.minusDays(1);
    }

    /** Start of {@code day} in this zone. */
    public Instant start(LocalDate day) {
        return day.atStartOfDay(zone).toInstant();
    }

    /** {@code timezone} as sent; UTC when absent. */
    public static ZoneId zone(String timezone) {
        if (timezone == null || timezone.isBlank()) {
            return ZoneId.of("UTC");
        }
        try {
            return ZoneId.of(timezone.trim());
        } catch (DateTimeException e) {
            throw new InvalidRequestException(
                    "timezone: '%s' is not a time zone; send an IANA name such as Asia/Kolkata".formatted(timezone));
        }
    }

    public static AnalyticsWindow resolve(String period, LocalDate from, LocalDate to, String timezone,
                                          Instant now) {
        ZoneId zone = zone(timezone);
        LocalDate today = LocalDate.ofInstant(now, zone);
        if (from != null || to != null) {
            if (from == null) {
                throw new InvalidRequestException("from: from is required with to; send both from and to");
            }
            if (to == null) {
                throw new InvalidRequestException("to: to is required with from; send both from and to");
            }
            if (to.isBefore(from)) {
                throw new InvalidRequestException("to: to is before from; must be on or after from");
            }
            AnalyticsWindow window = new AnalyticsWindow("CUSTOM", zone, from, to);
            if (window.days() > MAX_DAYS) {
                throw new InvalidRequestException("to: The range is %d days; the most is %d"
                        .formatted(window.days(), MAX_DAYS));
            }
            return window;
        }
        String code = period == null || period.isBlank() ? "30D" : period.trim().toUpperCase(Locale.ROOT);
        int days = switch (code) {
            case "TODAY" -> 1;
            case "7D" -> 7;
            case "30D" -> 30;
            case "90D" -> 90;
            default -> throw new InvalidRequestException(
                    "period: '%s' is not a period; must be TODAY, 7D, 30D or 90D, or send from and to"
                            .formatted(period));
        };
        return new AnalyticsWindow(code, zone, today.minusDays(days - 1L), today);
    }
}
