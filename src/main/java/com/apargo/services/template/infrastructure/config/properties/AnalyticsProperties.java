package com.apargo.services.template.infrastructure.config.properties;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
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

    private MetaFigures metaFigures = new MetaFigures();

    /** The cache in front of Meta's {@code template_analytics} (doc 98 task 5.2). */
    @Getter
    @Setter
    public static class MetaFigures {

        private Duration cacheTtl = Duration.ofHours(1);

        private long cacheMaxEntries = 2000;
    }

    @Getter
    @Setter
    public static class CountingSince {

        /** First day of template status, quality and category history. */
        private LocalDate templateHistory;
    }
}
