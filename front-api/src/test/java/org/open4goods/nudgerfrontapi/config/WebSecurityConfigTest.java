package org.open4goods.nudgerfrontapi.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.open4goods.nudgerfrontapi.config.properties.SecurityProperties;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

/**
 * Unit tests for {@link WebSecurityConfig}.
 */
class WebSecurityConfigTest {

    @Test
    void shouldCreateJwtDecoder() {
        SecurityProperties properties = new SecurityProperties();
        properties.setJwtSecret("0123456789012345678901234567890123456789012345678901234567890123");

        JwtDecoder decoder = new WebSecurityConfig(properties, new ActuatorMonitorCredentials()).jwtDecoder();

        assertThat(decoder).isNotNull();
    }

    @Test
    void shouldDecodeATokenItsEncoderSigned() {
        SecurityProperties properties = new SecurityProperties();
        properties.setJwtSecret("0123456789012345678901234567890123456789012345678901234567890123");
        WebSecurityConfig config = new WebSecurityConfig(properties, new ActuatorMonitorCredentials());
        JwtClaimsSet claims = JwtClaimsSet.builder().subject("reader").build();

        String token = config.jwtEncoder()
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();

        assertThat(config.jwtDecoder().decode(token).getSubject()).isEqualTo("reader");
    }
}
