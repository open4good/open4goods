package org.open4goods.services.prompt.service.provider;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.open4goods.services.prompt.config.GenAiServiceType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Registry for GenAI providers.
 * <p>
 * A provider can be absent in two ways: disabled on purpose by the configuration (a
 * {@link DisabledGenAiProvider} bean says so), or missing. In both cases a prompt bound to it
 * fails when it is called, not at startup.
 * </p>
 */
@Component
public class ProviderRegistry {

    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(ProviderRegistry.class);

    private final Map<GenAiServiceType, GenAiProvider> providers;

    private final Map<GenAiServiceType, String> disabledReasons;

    /**
     * Builds the registry from the provider beans and the providers disabled by configuration.
     *
     * @param providers         the registered providers
     * @param disabledProviders the providers the configuration leaves out on purpose
     */
    @Autowired
    public ProviderRegistry(List<GenAiProvider> providers, ObjectProvider<DisabledGenAiProvider> disabledProviders) {
        this(providers, disabledProviders.orderedStream().toList());
    }

    /**
     * Builds the registry from the given providers, none disabled.
     *
     * @param providers the registered providers
     */
    public ProviderRegistry(List<GenAiProvider> providers) {
        this(providers, List.<DisabledGenAiProvider>of());
    }

    /**
     * Builds the registry from the given providers and disabled providers.
     *
     * @param providers         the registered providers
     * @param disabledProviders the providers the configuration leaves out on purpose
     */
    public ProviderRegistry(List<GenAiProvider> providers, List<DisabledGenAiProvider> disabledProviders) {
        logger.info("DEBUG: ProviderRegistry initializing with {} providers: {}", providers.size(), providers);
        this.providers = providers.stream()
                .map(p -> {
                    logger.info("DEBUG: Registering provider: {} for service: {}", p.getClass().getSimpleName(), p.service());
                    return p;
                })
                .collect(Collectors.toMap(GenAiProvider::service, Function.identity()));
        this.disabledReasons = disabledProviders.stream()
                .filter(d -> !this.providers.containsKey(d.service()))
                .collect(Collectors.toMap(DisabledGenAiProvider::service, DisabledGenAiProvider::reason,
                        (first, second) -> first));
        if (!disabledReasons.isEmpty()) {
            logger.info("GenAI providers disabled by configuration: {}", disabledReasons);
        }
    }

    /**
     * Returns the provider of a service.
     *
     * @param serviceType the service asked for by a prompt
     * @return the registered provider
     * @throws GenAiProviderDisabledException when the configuration disables the provider on purpose
     * @throws IllegalStateException when the provider is missing
     */
    public GenAiProvider getProvider(GenAiServiceType serviceType) {
        GenAiProvider provider = providers.get(serviceType);
        if (provider == null) {
            String reason = disabledReasons.get(serviceType);
            if (reason != null) {
                throw new GenAiProviderDisabledException(serviceType, reason);
            }
            throw new IllegalStateException("No provider configured for " + serviceType);
        }
        return provider;
    }

    /**
     * @param serviceType a GenAI service
     * @return whether a provider is registered for it
     */
    public boolean hasProvider(GenAiServiceType serviceType) {
        return providers.containsKey(serviceType);
    }

    /**
     * @param serviceType a GenAI service
     * @return whether the configuration leaves its provider out on purpose, with no provider registered
     */
    public boolean isDisabled(GenAiServiceType serviceType) {
        return disabledReasons.containsKey(serviceType);
    }
}
