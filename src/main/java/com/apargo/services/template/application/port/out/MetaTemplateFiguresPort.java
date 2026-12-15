package com.apargo.services.template.application.port.out;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/** Meta's {@code template_analytics} for one template (doc 98 task 5.2). */
public interface MetaTemplateFiguresPort {

    /**
     * The days from {@code from} to {@code to}, both inclusive, in the WABA's time zone at Meta.
     *
     * @param fallbackZone zone to read Meta's timestamps in when it does not name the WABA's
     * @throws com.apargo.services.template.common.exception.ExternalServiceException
     *         when Meta refuses the call, fails or does not answer
     */
    Figures fetch(String wabaId, String accessToken, String metaTemplateId, LocalDate from, LocalDate to,
                  ZoneId fallbackZone);

    /**
     * @param timezone the WABA's zone as Meta named it; null when it did not
     * @param days     only days Meta reported, oldest first, one entry per day
     */
    record Figures(String timezone, List<Day> days) {
    }

    /** One day. A number Meta left out is null. */
    record Day(LocalDate date, Long sent, Long delivered, Long read, List<Click> clicks, BigDecimal amountSpent) {
    }

    /**
     * @param type       Meta's word: {@code url_button}, {@code unique_url_button}, {@code quick_reply_button}
     * @param buttonText the button's label
     */
    record Click(String type, String buttonText, long count) {
    }
}
