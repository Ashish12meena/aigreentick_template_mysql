package com.apargo.services.template.infrastructure.client.account;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * The fields of waba-service's {@code WabaPhoneNumberRefResponse} this service reads: whose number
 * it is and which WABA account it belongs to. Unknown fields are ignored.
 */
@Getter
@Setter
public class WabaPhoneNumberRefResponse {
    private Long id;
    private Long organizationId;
    /** The projects that may use the number. */
    private List<Long> projectIds;
    /** waba-service's own id of the number's WABA account, not Meta's WABA id. */
    private Long wabaAccountId;

    public boolean usableFromProject(Long projectId) {
        return projectIds != null && projectIds.contains(projectId);
    }
}
