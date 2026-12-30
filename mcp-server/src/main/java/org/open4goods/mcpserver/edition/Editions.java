package org.open4goods.mcpserver.edition;

import java.net.URI;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.exception.InvalidInputException;
import org.open4goods.mcpserver.service.InputLimits;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * The open editions, and the one a call asks for (ADR 0022, amendment of 2026-12-30).
 *
 * <p>An edition is open when the configuration gives its public address ({@code mcp.site-base-url} for France,
 * {@code mcp.edition-base-urls.<tag>} for the others) and the server has its texts in its language.</p>
 */
@Component
public class Editions {

    private static final Logger LOGGER = LoggerFactory.getLogger(Editions.class);

    /** A language and a country, in any case, as {@link #find} reads them. */
    private static final Pattern TAG_FORM = Pattern.compile("[A-Za-z]{2,3}-[A-Za-z]{2}");

    private final Map<Edition, String> baseUrls = new EnumMap<>(Edition.class);

    /**
     * @param properties server settings (public address of each edition)
     * @throws IllegalStateException for an address that is not an http(s) URL, a tag that is not an edition, or no
     *                               address for France
     */
    public Editions(McpServerProperties properties) {
        baseUrls.put(Edition.FR_FR, baseUrl(Edition.FR_FR, properties.getSiteBaseUrl()));
        properties.getEditionBaseUrls().forEach((tag, url) -> {
            Edition edition = byTag(tag).filter(known -> known != Edition.FR_FR).orElseThrow(
                    () -> new IllegalStateException("mcp.edition-base-urls: no edition to open under the tag " + tag));
            if (!StringUtils.hasText(url)) {
                return;
            }
            String baseUrl = baseUrl(edition, url);
            if (edition.translated()) {
                baseUrls.put(edition, baseUrl);
            }
            else {
                LOGGER.warn("Edition {} has an address but stays closed: the server has no text in its language", tag);
            }
        });
        LOGGER.info("Open editions: {}", openTags());
    }

    /**
     * @return the tags of the open editions, France first
     */
    public List<String> openTags() {
        return baseUrls.keySet().stream().map(Edition::tag).toList();
    }

    /**
     * @param tag {@code edition} argument of a tool, possibly {@code null}
     * @return the edition, France for an absent or blank tag, empty when it is unknown or closed
     */
    public Optional<Edition> find(String tag) {
        return StringUtils.hasText(tag) ? byTag(tag.trim()).filter(baseUrls::containsKey) : Optional.of(Edition.FR_FR);
    }

    /**
     * @param tag {@code edition} argument of a tool, possibly {@code null}
     * @return the edition, France for an absent or blank tag
     * @throws InvalidInputException when it is unknown or closed: never the prices of France in its place
     */
    public Edition require(String tag) {
        return find(tag).orElseThrow(() -> new InvalidInputException(refusal(tag.trim()) + " Éditions ouvertes : "
                + String.join(", ", openTags()) + ". fr-FR donne les prix et les marchands de France."));
    }

    /** Names the country as not covered only when the tag gives one that no open edition has: not for {@code fr}. */
    private String refusal(String tag) {
        String quoted = InputLimits.echo(tag);
        if (!TAG_FORM.matcher(tag).matches()) {
            return "edition s'écrit langue-PAYS, comme fr-FR : " + quoted + " n'a pas cette forme.";
        }
        String country = tag.substring(tag.indexOf('-') + 1);
        if (baseUrls.keySet().stream().anyMatch(open -> open.market().equalsIgnoreCase(country))) {
            return "Nudger ne couvre pas ce pays dans cette langue : l'édition " + quoted + " n'est pas ouverte.";
        }
        return "Nudger ne couvre pas encore ce pays : l'édition " + quoted + " n'est pas ouverte.";
    }

    /**
     * @param edition an open edition
     * @return its public address, without trailing slash
     */
    public String baseUrl(Edition edition) {
        String baseUrl = baseUrls.get(edition);
        if (baseUrl == null) {
            throw new IllegalStateException("Edition " + edition.tag() + " is closed");
        }
        return baseUrl;
    }

    private static Optional<Edition> byTag(String tag) {
        return Arrays.stream(Edition.values()).filter(edition -> edition.tag().equalsIgnoreCase(tag)).findFirst();
    }

    private static String baseUrl(Edition edition, String url) {
        String trimmed = url == null ? "" : url.trim().replaceAll("/+$", "");
        if (!trimmed.matches("https?://.+") || URI.create(trimmed).getHost() == null) {
            throw new IllegalStateException("The public address of the edition " + edition.tag()
                    + " must be an http(s) URL");
        }
        return trimmed;
    }
}
