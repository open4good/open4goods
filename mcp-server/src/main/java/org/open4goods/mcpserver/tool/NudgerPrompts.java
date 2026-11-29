package org.open4goods.mcpserver.tool;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.mcpserver.service.EcoProductService;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncPromptSpecification;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema.ErrorCodes;
import io.modelcontextprotocol.spec.McpSchema.GetPromptRequest;
import io.modelcontextprotocol.spec.McpSchema.GetPromptResult;
import io.modelcontextprotocol.spec.McpSchema.Prompt;
import io.modelcontextprotocol.spec.McpSchema.PromptArgument;
import io.modelcontextprotocol.spec.McpSchema.PromptMessage;
import io.modelcontextprotocol.spec.McpSchema.Role;
import io.modelcontextprotocol.spec.McpSchema.TextContent;

/**
 * MCP prompts of the Nudger server: templates the user picks in the assistant, each a short French request that
 * names the tools to call (ADR 0022, amendment of 2026-11-29).
 *
 * <p>Every request asks for the covered categories first, for no ImpactScore outside them, for the used and
 * refurbished offers and for the affiliate links to be said. The texts state facts and the order of the tools; they
 * promote no product.</p>
 *
 * <p>They are SDK prompt specifications ({@code McpPromptConfig}) rather than {@code @McpPrompt} methods: the
 * annotation callback turns any exception, an {@link McpError} included, into an error naming the method and its
 * class. Here a wrong argument is a JSON-RPC {@code INVALID_PARAMS} error carrying a French message only.</p>
 *
 * <p>Arguments are the user's text: they are bounded ({@value #MAX_ARGUMENT_LENGTH} characters), never logged, and
 * only repeated in the message the user asked for.</p>
 */
@Component
public class NudgerPrompts {

    /** Longest argument value. */
    static final int MAX_ARGUMENT_LENGTH = 200;

    private static final String TOOLS_ORDER = "Utilise les outils Nudger dans cet ordre :";
    private static final String COVERAGE = "1. list_categories : catégories notées par Nudger. Hors de ces catégories, "
            + "Nudger ne donne pas d'ImpactScore : n'en attribue aucun.";
    private static final String AFFILIATION = "Un lien marchand de Nudger est un lien affilié : précise-le si tu en "
            + "donnes un.";

    /**
     * @return the prompts with their handlers, as the stateless server registers them
     */
    public List<SyncPromptSpecification> specifications() {
        return List.of(
                specification(new Prompt("choisir-un-appareil-sobre", "Choisir un appareil sobre",
                        "Recherche d'un appareil classé par ImpactScore dans une catégorie notée par Nudger, avec un "
                                + "budget et des contraintes.",
                        List.of(new PromptArgument("categorie", "Catégorie",
                                        "Type d'appareil, par exemple lave-linge ou réfrigérateur.", true),
                                new PromptArgument("budget", "Budget", "Budget en euros, par exemple 600 €.", false),
                                new PromptArgument("contraintes", "Contraintes",
                                        "Contraintes : capacité, dimensions, bruit, pose...", false))),
                        arguments -> chooseAnAppliance(arguments.get("categorie"), arguments.get("budget"),
                                arguments.get("contraintes"))),
                specification(new Prompt("comparer-avant-achat", "Comparer avant d'acheter",
                        "Comparaison de deux ou trois produits (GTIN ou nom) sur l'ImpactScore, les critères, la "
                                + "capacité et le prix.",
                        List.of(new PromptArgument("produit1", "Premier produit",
                                        "Premier produit : GTIN ou marque et modèle.", true),
                                new PromptArgument("produit2", "Deuxième produit",
                                        "Deuxième produit : GTIN ou marque et modèle.", true),
                                new PromptArgument("produit3", "Troisième produit", "Troisième produit, facultatif.",
                                        false))),
                        arguments -> compareBeforeBuying(arguments.get("produit1"), arguments.get("produit2"),
                                arguments.get("produit3"))),
                specification(new Prompt("neuf-ou-reconditionne", "Neuf ou reconditionné",
                        "Prix neuf et offres d'occasion ou reconditionnées d'un produit (GTIN), avec son ImpactScore "
                                + "quand sa catégorie est notée.",
                        List.of(new PromptArgument("gtin", "GTIN",
                                "GTIN (code-barres EAN) du produit, 8 à 14 chiffres.", true))),
                        arguments -> newOrRefurbished(arguments.get("gtin"))));
    }

    /**
     * @param categorie   type of appliance
     * @param budget      budget, possibly {@code null}
     * @param contraintes constraints (size, noise, installation...), possibly {@code null}
     * @return the request
     */
    GetPromptResult chooseAnAppliance(String categorie, String budget, String contraintes) {
        String category = required("categorie", categorie);
        String text = String.join("\n",
                "Je cherche un appareil : " + category + ". Budget : " + optional("budget", budget, "non précisé")
                        + ". Contraintes : " + optional("contraintes", contraintes, "aucune") + ".",
                TOOLS_ORDER,
                COVERAGE,
                "2. list_category_filters, puis search_products avec categoryId, maxPrice et filters : produits classés "
                        + "par ImpactScore.",
                "3. get_product ou find_better_alternatives pour la capacité, les critères et le prix.",
                "Indique les offres d'occasion ou reconditionnées quand il y en a (hasUsedOffers, "
                        + "find_used_alternatives). " + AFFILIATION);
        return result("Choisir un appareil sobre", text);
    }

    /**
     * @param produit1 first product, GTIN or name
     * @param produit2 second product, GTIN or name
     * @param produit3 third product, possibly {@code null}
     * @return the request
     */
    GetPromptResult compareBeforeBuying(String produit1, String produit2, String produit3) {
        String products = Stream.of(required("produit1", produit1), required("produit2", produit2),
                        optional("produit3", produit3, null))
                .filter(Objects::nonNull)
                .collect(Collectors.joining(" ; "));
        String text = String.join("\n",
                "Compare ces produits : " + products + ".",
                TOOLS_ORDER,
                COVERAGE,
                "2. search_products avec query pour trouver le GTIN d'un produit donné par son nom, puis "
                        + "compare_products avec les GTIN.",
                "3. Les ImpactScore ne se comparent qu'au sein d'une même catégorie ; un produit non noté n'a pas de "
                        + "note.",
                "Indique les offres d'occasion ou reconditionnées quand il y en a (find_used_alternatives), et le "
                        + "prix par rapport à l'historique (price_advice). " + AFFILIATION);
        return result("Comparer avant d'acheter", text);
    }

    /**
     * @param gtin product GTIN
     * @return the request
     */
    GetPromptResult newOrRefurbished(String gtin) {
        String code = required("gtin", gtin);
        if (!code.matches(EcoProductService.GTIN_PATTERN)) {
            throw invalid("gtin invalide : 8 à 14 chiffres attendus.");
        }
        String text = String.join("\n",
                "Pour le produit de GTIN " + code + ", compare l'achat neuf et l'achat d'occasion ou reconditionné.",
                TOOLS_ORDER,
                COVERAGE,
                "2. get_product : ImpactScore si sa catégorie est notée, meilleure offre neuve.",
                "3. find_used_alternatives : offres d'occasion et reconditionnées, économie par rapport au neuf.",
                "4. price_advice : prix neuf actuel par rapport à son historique.",
                AFFILIATION);
        return result("Neuf ou reconditionné", text);
    }

    private static SyncPromptSpecification specification(Prompt prompt,
            Function<Map<String, String>, GetPromptResult> handler) {
        return new SyncPromptSpecification(prompt, (context, request) -> handler.apply(arguments(request)));
    }

    /**
     * @return the arguments of the request as text, a JSON number or boolean as its text
     */
    private static Map<String, String> arguments(GetPromptRequest request) {
        if (request == null || request.arguments() == null) {
            return Map.of();
        }
        return request.arguments().entrySet().stream()
                .filter(entry -> entry.getKey() != null && entry.getValue() != null)
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> String.valueOf(entry.getValue())));
    }

    private static GetPromptResult result(String description, String text) {
        return new GetPromptResult(description, List.of(new PromptMessage(Role.USER, new TextContent(text))));
    }

    /**
     * @return the trimmed value of a required argument
     * @throws McpError when it is blank or too long
     */
    private static String required(String name, String value) {
        if (!StringUtils.hasText(value)) {
            throw invalid(name + " est obligatoire.");
        }
        return optional(name, value, null);
    }

    /**
     * @return the trimmed value, {@code absent} when it is blank
     * @throws McpError when it is too long
     */
    private static String optional(String name, String value, String absent) {
        if (!StringUtils.hasText(value)) {
            return absent;
        }
        String trimmed = value.trim();
        if (trimmed.length() > MAX_ARGUMENT_LENGTH) {
            throw invalid(name + " est trop long : " + MAX_ARGUMENT_LENGTH + " caractères au plus.");
        }
        return trimmed;
    }

    /**
     * @return an error the stateless server answers as is: its JSON-RPC error carries the French message only
     */
    private static McpError invalid(String message) {
        return McpError.builder(ErrorCodes.INVALID_PARAMS).message(message).build();
    }
}
