package org.open4goods.services.prompt.service.provider;

import org.open4goods.services.prompt.config.GenAiServiceType;

/**
 * Marks a GenAI provider that the configuration deliberately leaves out, for example Gemini
 * when no Vertex project id is configured.
 * <p>
 * {@link ProviderRegistry} uses it to tell a disabled provider from a missing one: a prompt
 * bound to a disabled provider fails when it is called, with {@link #reason()} in the error,
 * and does not turn the prompt health indicator DOWN.
 * </p>
 *
 * @param service the provider left out
 * @param reason  why it is left out, quoted in the error raised when a prompt asks for it
 */
public record DisabledGenAiProvider(GenAiServiceType service, String reason) {
}
