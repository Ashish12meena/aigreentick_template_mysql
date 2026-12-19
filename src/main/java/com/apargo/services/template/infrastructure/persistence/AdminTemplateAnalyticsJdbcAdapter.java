package com.apargo.services.template.infrastructure.persistence;

import com.apargo.services.template.application.port.out.AdminTemplateAnalyticsPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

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
    public List<StatusChange> statusChanges(Long organizationId, Long projectId, Instant from, Instant to) {
        // LEFT JOIN: history outlives its template. Soft-deleted templates keep their row (and so their
        // organization); a row that is gone leaves the organization null.
        String sql = "SELECT t.organization_id, h.changed_at, h.value_before, h.value_after, "
                + "CASE WHEN h.value_after = 'REJECTED' THEN h.reason END AS reason "
                + "FROM template_status_history h "
                + "LEFT JOIN whatsapp_templates t ON t.id = h.template_id "
                + "WHERE h.change_type = 'STATUS' AND h.changed_at >= :from AND h.changed_at < :to"
                + (organizationId == null ? "" : " AND t.organization_id = :organizationId")
                + (projectId == null ? "" : " AND h.project_id = :projectId")
                + " ORDER BY h.change_type, h.changed_at, h.template_id, h.id"; // idx_type_changed order
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("organizationId", organizationId)
                .addValue("projectId", projectId)
                .addValue("from", LocalDateTime.ofInstant(from, ZoneOffset.UTC))
                .addValue("to", LocalDateTime.ofInstant(to, ZoneOffset.UTC));
        return jdbc.query(sql, params, (rs, i) -> new StatusChange(
                rs.getObject("organization_id", Long.class),
                rs.getObject("changed_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                rs.getString("value_before"), rs.getString("value_after"), rs.getString("reason")));
    }
}
