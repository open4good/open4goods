package org.open4goods.api.services.impactscore;

import java.util.ArrayList;
import java.util.List;

import org.open4goods.model.ai.AiGeneratedField;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The answer the {@code impactscore-generation} prompt asks for: one weight per criterion, with its
 * justification and its sources (GOU-5819). Every field is required, so the JSON schema stays valid in the
 * strict mode of the providers.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WeightsAnswer {

    @JsonProperty(value = "criteria", required = true)
    @AiGeneratedField(instruction = "Un objet par critère de la liste, ni plus ni moins")
    public List<Criterion> criteria = new ArrayList<>();

    @JsonProperty(value = "searches", required = true)
    @AiGeneratedField(instruction = "Les requêtes de recherche web que tu as lancées, telles quelles")
    public List<String> searches = new ArrayList<>();

    /** The weight of one criterion and why. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Criterion {

        @JsonProperty(value = "criterion", required = true)
        @AiGeneratedField(instruction = "La clé du critère, recopiée exactement")
        public String criterion;

        @JsonProperty(value = "weight", required = true)
        @AiGeneratedField(instruction = "Le poids, entre 0 et 1, trois décimales ; la somme des poids vaut 1")
        public double weight;

        @JsonProperty(value = "impact", required = true)
        @AiGeneratedField(instruction = "L'impact environnemental que le critère représente pour cette catégorie")
        public String impact;

        @JsonProperty(value = "real_gap", required = true)
        @AiGeneratedField(instruction = "L'écart réel entre les produits du marché sur ce critère")
        public String realGap;

        @JsonProperty(value = "figure", required = true)
        @AiGeneratedField(instruction = "Un chiffre qui fonde le poids, avec son unité")
        public String figure;

        @JsonProperty(value = "sources", required = true)
        @AiGeneratedField(instruction = "Les sources du chiffre et du poids, deux au moins au-dessus de 0,45")
        public List<Source> sources = new ArrayList<>();

        @JsonProperty(value = "public_sentence_fr", required = true)
        @AiGeneratedField(instruction = "Une phrase publiable en français qui explique le poids au public")
        public String publicSentenceFr;

        @JsonProperty(value = "overlaps_with", required = true)
        @AiGeneratedField(instruction = "Les critères de la liste qui mesurent en partie le même impact")
        public List<String> overlapsWith = new ArrayList<>();
    }

    /** A page that supports a weight, with the exact sentence quoted from it. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Source {

        @JsonProperty(value = "url", required = true)
        @AiGeneratedField(instruction = "L'adresse de la page ouverte, qui doit répondre")
        public String url;

        @JsonProperty(value = "title", required = true)
        @AiGeneratedField(instruction = "Le titre de la page")
        public String title;

        @JsonProperty(value = "quote", required = true)
        @AiGeneratedField(instruction = "Une phrase recopiée mot pour mot de la page")
        public String quote;

        @JsonProperty(value = "celex", required = true)
        @AiGeneratedField(instruction = "Le numéro CELEX d'un texte de l'UE (ex. 32019R2016), sinon une chaîne vide")
        public String celex;
    }
}
