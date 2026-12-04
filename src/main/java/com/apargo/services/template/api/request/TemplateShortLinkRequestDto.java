package com.apargo.services.template.api.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One tracked URL button (doc 84): which short link the builder put on which button.
 *
 * <p>{@code cardIndex} follows the variables' convention: -1 for a top-level button, else the
 * carousel card's position. Rules that need the rest of the template (the button exists, is a URL
 * button, its url ends in this code) are in {@code ClickTrackingValidator}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TemplateShortLinkRequestDto {

    @NotNull(message = "shortLinks buttonIndex is required")
    @Min(value = 0, message = "shortLinks buttonIndex must be 0 or greater")
    private Integer buttonIndex;

    @Min(value = -1, message = "shortLinks cardIndex must be -1 (not a carousel card) or greater")
    private Integer cardIndex = -1;

    @NotBlank(message = "shortLinks shortLinkId is required")
    @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
            message = "shortLinks shortLinkId must be a UUID")
    private String shortLinkId;

    /** Where the short link redirects. Stored and returned for display; Meta never sees it. */
    @Size(max = 2048, message = "shortLinks originalUrl must be at most 2048 characters")
    private String originalUrl;

    /** cardIndex with null read as -1. */
    public int card() {
        return cardIndex == null ? -1 : cardIndex;
    }
}
