package org.open4goods.nudgerfrontapi.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Session of the beta service login (GOU-4879): an access token, never a refresh token.
 */
public record ServiceSessionDto(
        @Schema(description = "Read-only JWT access token, valid 30 minutes at most.")
        String accessToken
) {
}
