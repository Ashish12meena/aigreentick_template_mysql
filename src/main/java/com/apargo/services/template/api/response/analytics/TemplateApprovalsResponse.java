package com.apargo.services.template.api.response.analytics;

import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ApprovalCounts;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ApprovalReport;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.ReasonCount;
import com.apargo.services.template.application.port.in.TemplateApprovalAnalyticsUseCase.TemplateChange;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** {@code GET /api/v1/analytics/template-approvals} (doc 98 task 2.5). */
@Schema(name = "AnalyticsTemplateApprovalsResponse", description = "Template submissions and Meta's decisions")
public record TemplateApprovalsResponse(
        @Schema(description = "TODAY, 7D, 30D, 90D or CUSTOM", example = "30D") String period,
        @Schema(description = "The zone the days are in, as sent (UTC when not sent)", example = "Asia/Kolkata")
        String timezone,
        LocalDate from,
        LocalDate to,
        @Schema(description = "Fields null when the period starts before history was recorded")
        ApprovalCounts totals,
        Comparison comparison,
        @Schema(description = "Every day of the period; fields null before history was recorded")
        List<ApprovalCounts> series,
        @Schema(description = "Meta's reasons for rejections in the period, most frequent first, at most 10")
        List<ReasonCount> rejectionReasons,
        @Schema(description = "Template quality changes in the period, oldest first") List<TemplateChange> qualityChanges,
        @Schema(description = "Template category changes in the period, oldest first")
        List<TemplateChange> categoryChanges,
        Instant asOf) {

    @Schema(name = "AnalyticsTemplateApprovalsComparison", description = "The same number of days just before 'from'")
    public record Comparison(LocalDate previousFrom, LocalDate previousTo,
                             @Schema(description = "null when that stretch starts before history was recorded")
                             Long submitted, Long approved, Long rejected, Double approvalRate,
                             @Schema(description = "Change of approvalRate in percentage points")
                             Double approvalRateChangePts) {
    }

    public static TemplateApprovalsResponse of(ApprovalReport r) {
        return new TemplateApprovalsResponse(r.period(), r.timezone(), r.from(), r.to(), r.totals(),
                comparison(r.totals(), r.previousFrom(), r.previousTo(), r.previous()),
                r.series(), r.rejectionReasons(), r.qualityChanges(), r.categoryChanges(), r.asOf());
    }

    /** The previous stretch and the change of the approval rate; the admin report uses it too. */
    static Comparison comparison(ApprovalCounts totals, LocalDate previousFrom, LocalDate previousTo,
                                 ApprovalCounts p) {
        Double pts = totals.approvalRate() == null || p.approvalRate() == null ? null
                : BigDecimal.valueOf(totals.approvalRate() - p.approvalRate())
                .setScale(1, RoundingMode.HALF_UP).doubleValue();
        return new Comparison(previousFrom, previousTo, p.submitted(), p.approved(), p.rejected(),
                p.approvalRate(), pts);
    }
}
