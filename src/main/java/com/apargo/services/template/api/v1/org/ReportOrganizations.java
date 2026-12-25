package com.apargo.services.template.api.v1.org;

import com.apargo.services.template.common.constant.ApiHeaders;
import com.apargo.services.template.common.exception.InvalidHeaderException;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The organizations an organization report covers (doc 109 §7): {@code X-Org-Ids} when the gateway
 * sends it (an organization with its children), otherwise {@code X-Org-Id}. Never every organization:
 * without either header the request is refused.
 */
public final class ReportOrganizations {

    private ReportOrganizations() {
    }

    public static Set<Long> from(Long organizationId, String organizationIds) {
        if (organizationIds == null || organizationIds.isBlank()) {
            if (organizationId == null) {
                throw new InvalidHeaderException("Missing required header '" + ApiHeaders.ORG_ID + "'");
            }
            return Set.of(organizationId);
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (String part : organizationIds.split(",", -1)) {
            ids.add(positive(part.trim()));
        }
        return ids;
    }

    private static long positive(String value) {
        try {
            long id = Long.parseLong(value);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException e) {
            // falls through to the rejection below
        }
        throw new InvalidHeaderException("Invalid header '" + ApiHeaders.ORG_IDS
                + "': must be positive numbers separated by commas");
    }
}
