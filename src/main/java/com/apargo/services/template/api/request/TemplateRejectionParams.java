package com.apargo.services.template.api.request;

import com.apargo.services.template.api.validation.OneOf;
import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.application.port.in.TemplateApprovalListUseCase.RejectionQuery;
import com.apargo.services.template.domain.enums.TemplateCategory;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.util.List;

/** The parameters of the rejected templates list and its download. */
@Schema(name = "TemplateRejectionParams")
public record TemplateRejectionParams(

        @Schema(description = "TODAY, 7D, 30D (default) or 90D", example = "30D")
        String period,

        @Schema(description = "Custom first day", example = "2026-12-01")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate from,

        @Schema(description = "Custom last day", example = "2026-12-17")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        LocalDate to,

        @Schema(description = "IANA time zone for the days; default UTC", example = "Asia/Kolkata")
        String timezone,

        @Schema(description = "Only this organization", example = "5")
        @Positive
        Long organizationId,

        @Schema(description = "Only this project", example = "798")
        @Positive
        Long projectId,

        @Schema(description = "A reason of the report's topRejectionReasons, exactly as sent there",
                example = "INVALID_FORMAT")
        String reason,

        @Schema(description = "MARKETING, UTILITY or AUTHENTICATION, comma-separated", example = "MARKETING")
        List<TemplateCategory> category,

        @Schema(description = "Part of the template name", example = "diwali")
        @Size(max = 200)
        String search,

        @Schema(description = "rejectedAt (default), submittedAt or templateName", example = "rejectedAt")
        String sort,

        @Schema(description = "desc (default) or asc", example = "desc")
        @OneOf(value = {"asc", "desc"}, ignoreCase = true)
        String order) {

    public RejectionQuery toQuery(ReportScope scope) {
        return new RejectionQuery(scope, period, from, to, timezone, reason, category, search, sort,
                !"asc".equalsIgnoreCase(order));
    }
}
