package com.apargo.services.template.application.port.in;

import java.util.Set;

/**
 * Whose figures a report covers (doc 109 §6.3). The same report serves platform admins (every
 * organization) and organization users (the organizations the gateway sent).
 *
 * @param allowedOrganizationIds the organizations the caller may see; null only for {@link #system}
 * @param organizationId         the {@code organizationId} filter, or null
 * @param projectId              the {@code projectId} filter, or null
 */
public record ReportScope(Set<Long> allowedOrganizationIds, Long organizationId, Long projectId) {

    /** Every organization, for platform admins. */
    public static ReportScope system(Long organizationId, Long projectId) {
        return new ReportScope(null, organizationId, projectId);
    }

    /** Only these organizations; the filters narrow them and never add to them. */
    public static ReportScope within(Set<Long> allowedOrganizationIds, Long organizationId, Long projectId) {
        if (allowedOrganizationIds == null || allowedOrganizationIds.isEmpty()) {
            throw new IllegalArgumentException("An organization report needs at least one organization");
        }
        return new ReportScope(Set.copyOf(allowedOrganizationIds), organizationId, projectId);
    }

    /** The organizations to read: null = every one, empty = none (a filter outside the allowed ones). */
    public Set<Long> organizationIds() {
        if (organizationId == null) {
            return allowedOrganizationIds;
        }
        return allowedOrganizationIds == null || allowedOrganizationIds.contains(organizationId)
                ? Set.of(organizationId) : Set.of();
    }
}
