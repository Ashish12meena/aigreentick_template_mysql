package com.apargo.services.template.infrastructure.config.properties;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.LocalDate;

/**
 * Analytics reads (doc 98 task 2.5).
 *
 * <p>{@code countingSince.templateHistory}: the first day {@code template_status_history} has
 * complete data for. Earlier days answer {@code null} ("no data"), never 0. Set per environment at
 * go-live to the first full day after the recorder started; empty = not recorded yet.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "analytics")
public class AnalyticsProperties {

    private CountingSince countingSince = new CountingSince();

    @Getter
    @Setter
    public static class CountingSince {

        /** First day of template status, quality and category history. */
        private LocalDate templateHistory;
    }
}
