package com.apargo.services.template.application.port.in;

import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.ApprovalFilter;
import com.apargo.services.template.application.port.in.AdminTemplateAnalyticsUseCase.Ranking;
import com.apargo.services.template.domain.enums.TemplateCategory;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** The rejected templates behind the approvals report, and the report's files (issue 141). */
public interface TemplateApprovalListUseCase {

    RejectionPage rejections(RejectionQuery query, int page, int size);

    /** The rejections as a file, every row. Checked and read before this returns, as the next one. */
    ReportFile exportRejections(RejectionQuery query, String format);

    /** The report's ranking as a file, every row. */
    ReportFile exportApprovals(String period, LocalDate from, LocalDate to, String timezone, ReportScope scope,
                               Ranking ranking, String sort, boolean descending, ApprovalFilter filter,
                               String format);

    /**
     * @param timezone   IANA zone of the days; UTC when null
     * @param reason     a reason of the report's topRejectionReasons; null for all
     * @param categories null or empty for all
     * @param search     part of the template name
     * @param sort       rejectedAt (when null), submittedAt or templateName
     */
    record RejectionQuery(ReportScope scope, String period, LocalDate from, LocalDate to, String timezone,
                          String reason, List<TemplateCategory> categories, String search, String sort,
                          boolean descending) {
    }

    /**
     * One rejection: a template rejected twice is listed twice, as the report counts it. The template fields are
     * null when the template no longer exists.
     *
     * @param reason       Meta's reason, as in topRejectionReasons
     * @param reasonDetail Meta's explanation, when it gave one
     * @param submittedAt  when it was sent for review; null when that was not recorded
     */
    record RejectedTemplate(long templateId, String templateName, String category, String language,
                            Long organizationId, long projectId, String reason, String reasonDetail,
                            Instant submittedAt, Instant rejectedAt) {
    }

    record RejectionPage(List<RejectedTemplate> items, int page, int size, long totalItems) {
    }

    /** A checked file, ready to write. */
    record ReportFile(String fileName, String contentType, Body body) {
    }

    @FunctionalInterface
    interface Body {
        void writeTo(OutputStream out) throws IOException;
    }
}
