package org.open4goods.services.prompt.service.provider;

import org.open4goods.services.prompt.config.GenAiServiceType;

/**
 * Raised when a prompt asks for a provider that the configuration disables on purpose
 * (see {@link DisabledGenAiProvider}). It is not an external API failure: the prompt health
 * indicator stays UP (GOU-4154).
 */
public class GenAiProviderDisabledException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /**
     * @param service the disabled provider
     * @param reason  why the configuration disables it
     */
    public GenAiProviderDisabledException(GenAiServiceType service, String reason) {
        super("Provider " + service + " is disabled by configuration: " + reason);
    }
}
