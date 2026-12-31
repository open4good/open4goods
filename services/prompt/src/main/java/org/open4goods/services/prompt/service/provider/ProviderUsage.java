package org.open4goods.services.prompt.service.provider;

/**
 * What a call consumed, counted the same way for every provider, so that a vote can follow its budget (GOU-5819).
 *
 * @param inputTokens     every token read: the prompt, its cached part and the results of the tools
 * @param outputTokens    every token written, reasoning included
 * @param reasoningTokens the reasoning part of {@code outputTokens}, or null when the provider does not give it
 * @param searches        the web searches run, or null when the provider does not give them
 */
public record ProviderUsage(long inputTokens, long outputTokens, Long reasoningTokens, Integer searches) {
}
