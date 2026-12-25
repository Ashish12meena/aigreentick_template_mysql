package com.apargo.services.template.infrastructure.persistence;

import com.apargo.services.template.application.port.in.ReportScope;
import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

/**
 * SQL for the system template view (doc 107, P4). Plain JDBC: the read joins the history to the
 * templates for the organization across all projects, which the per-project JPA repositories do
 * not.
 *
 * <p>{@code changed_at} is {@code DATETIME(6)} holding UTC ({@code hibernate.jdbc.time_zone: UTC}).
 * Instants are bound and read as UTC {@link LocalDateTime}s, which the driver passes through
 * unchanged, so the JVM's own zone never matters.
 */
@Repository
@RequiredArgsConstructor
public class AdminTemplateAnalyticsJdbcAdapter implements AdminTemplateAnalyticsPort {

    private final NamedParameterJdbcTemplate jdbc;

    @Override
    public List<StatusChange> statusChanges(ReportScope scope, Instant from, Instant to) {
        // LEFT JOIN: history outlives its template. Soft-deleted templates keep their row (and so their
        // organization); a row that is gone leaves the organization null.
        String sql = "SELECT t.organization_id, h.project_id, h.changed_at, h.value_before, h.value_after, "
                + "CASE WHEN h.value_after = 'REJECTED' THEN h.reason END AS reason "
                + "FROM template_status_history h "
                + "LEFT JOIN whatsapp_templates t ON t.id = h.template_id "
                + "WHERE h.change_type = 'STATUS' AND h.changed_at >= :from AND h.changed_at < :to"
                + filter(scope)
                + " ORDER BY h.change_type, h.changed_at, h.template_id, h.id"; // idx_type_changed order
        return jdbc.query(sql, params(scope, from, to), (rs, i) -> new StatusChange(
                rs.getObject("organization_id", Long.class), rs.getLong("project_id"),
                rs.getObject("changed_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                rs.getString("value_before"), rs.getString("value_after"), rs.getString("reason")));
    }

    @Override
    public List<Rejection> rejections(ReportScope scope, Instant from, Instant to) {
        // Submitted is what the report counts as a submission (TemplateApprovalAnalyticsService.isSubmission).
        String sql = "SELECT h.template_id, t.name, t.category, t.language, t.organization_id, h.project_id, h.reason, "
                + "h.changed_at, (SELECT MAX(s.changed_at) FROM template_status_history s "
                + "WHERE s.template_id = h.template_id AND s.change_type = 'STATUS' AND s.changed_at <= h.changed_at "
                + "AND (s.value_after = 'SUBMITTED' OR (s.value_after = 'PENDING' "
                + "AND s.value_before IN ('APPROVED', 'REJECTED', 'PAUSED')))) AS submitted_at "
                + "FROM template_status_history h "
                + "LEFT JOIN whatsapp_templates t ON t.id = h.template_id "
                + "WHERE h.change_type = 'STATUS' AND h.value_after = 'REJECTED' "
                + "AND h.changed_at >= :from AND h.changed_at < :to"
                + filter(scope)
                + " ORDER BY h.changed_at DESC, h.id DESC";
        return jdbc.query(sql, params(scope, from, to), (rs, i) -> new Rejection(
                rs.getLong("template_id"), rs.getString("name"), rs.getString("category"), rs.getString("language"),
                rs.getObject("organization_id", Long.class), rs.getLong("project_id"), rs.getString("reason"),
                instant(rs, "submitted_at"), instant(rs, "changed_at")));
    }

    /** Conditions on the template {@code t} and the history {@code h}; empty for everything. */
    private static String filter(ReportScope scope) {
        Set<Long> organizationIds = scope.organizationIds();
        return (organizationIds == null ? ""
                : organizationIds.isEmpty() ? " AND FALSE" : " AND t.organization_id IN (:organizationIds)")
                + (scope.projectId() == null ? "" : " AND h.project_id = :projectId");
    }

    private static MapSqlParameterSource params(ReportScope scope, Instant from, Instant to) {
        return new MapSqlParameterSource()
                .addValue("organizationIds", scope.organizationIds())
                .addValue("projectId", scope.projectId())
                .addValue("from", LocalDateTime.ofInstant(from, ZoneOffset.UTC))
                .addValue("to", LocalDateTime.ofInstant(to, ZoneOffset.UTC));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
