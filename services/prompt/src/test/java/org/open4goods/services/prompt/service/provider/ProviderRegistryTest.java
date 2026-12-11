package org.open4goods.services.prompt.service.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.services.prompt.config.GenAiServiceType;

class ProviderRegistryTest {

    @Test
    void disabledProviderFailsWithItsReason() {
        ProviderRegistry registry = new ProviderRegistry(List.of(provider(GenAiServiceType.OPEN_AI)),
                List.of(new DisabledGenAiProvider(GenAiServiceType.GEMINI, "no Vertex project id configured.")));

        assertThat(registry.hasProvider(GenAiServiceType.OPEN_AI)).isTrue();
        assertThat(registry.getProvider(GenAiServiceType.OPEN_AI).service()).isEqualTo(GenAiServiceType.OPEN_AI);
        assertThat(registry.isDisabled(GenAiServiceType.GEMINI)).isTrue();
        assertThatThrownBy(() -> registry.getProvider(GenAiServiceType.GEMINI))
                .isInstanceOf(GenAiProviderDisabledException.class)
                .hasMessage("Provider GEMINI is disabled by configuration: no Vertex project id configured.");
    }

    @Test
    void missingProviderIsNotDisabled() {
        ProviderRegistry registry = new ProviderRegistry(List.of(provider(GenAiServiceType.OPEN_AI)));

        assertThat(registry.isDisabled(GenAiServiceType.GEMINI)).isFalse();
        assertThatThrownBy(() -> registry.getProvider(GenAiServiceType.GEMINI))
                .isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(GenAiProviderDisabledException.class)
                .hasMessage("No provider configured for GEMINI");
    }

    @Test
    void registeredProviderWinsOverDisabledMarker() {
        ProviderRegistry registry = new ProviderRegistry(List.of(provider(GenAiServiceType.GEMINI)),
                List.of(new DisabledGenAiProvider(GenAiServiceType.GEMINI, "ignored")));

        assertThat(registry.isDisabled(GenAiServiceType.GEMINI)).isFalse();
        assertThat(registry.getProvider(GenAiServiceType.GEMINI).service()).isEqualTo(GenAiServiceType.GEMINI);
    }

    private static GenAiProvider provider(GenAiServiceType service) {
        GenAiProvider provider = mock(GenAiProvider.class);
        when(provider.service()).thenReturn(service);
        return provider;
    }
}
