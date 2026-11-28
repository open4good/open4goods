package org.open4goods.nudgerfrontapi.service;

import org.open4goods.nudgerfrontapi.dto.profile.ProfileDashboardDto;
import org.open4goods.nudgerfrontapi.dto.profile.ProfileMetricsDto;
import org.open4goods.model.localization.DomainLanguage;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

/**
 * Service exposing profile dashboard aggregates for authenticated users.
 */
@Service
public class ProfileService {

    /**
     * Build the profile dashboard payload for the authenticated user.
     *
     * @param authentication current authentication principal
     * @param domainLanguage requested domain language
     * @return dashboard aggregate payload
     */
    public ProfileDashboardDto getDashboard(Authentication authentication, DomainLanguage domainLanguage) {
        String username = authentication != null ? authentication.getName() : "unknown";
        ProfileMetricsDto metrics = new ProfileMetricsDto(
                0,
                0,
                0,
                0L,
                0L,
                0L,
                0L,
                0.0,
                0.0,
                "EUR");

        return new ProfileDashboardDto(username, "basic", "pending", metrics);
    }
}
