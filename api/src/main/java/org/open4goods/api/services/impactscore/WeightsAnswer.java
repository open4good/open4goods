package org.open4goods.api.services.impactscore;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The answer the {@code impactscore-generation} prompt asks for: one weight per criterion, with its
 * justification and its sources (GOU-5819). Every field is required, so the JSON schema stays valid in the
 * strict mode of the providers. The prompt itself describes each field: {@code @AiGeneratedField} notes would name
 * them in Java style ({@code realGap}), not as in the schema ({@code real_gap}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WeightsAnswer {

    /** One object per criterion of the list, no more, no less. */
    @JsonProperty(value = "criteria", required = true)
    public List<Criterion> criteria = new ArrayList<>();

    /** The web search queries the model says it ran. */
    @JsonProperty(value = "searches", required = true)
    public List<String> searches = new ArrayList<>();

    /** The weight of one criterion and why. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Criterion {

        /** The criterion key, as given. */
        @JsonProperty(value = "criterion", required = true)
        public String criterion;

        /** The weight, 0 to 1; the weights sum to 1. */
        @JsonProperty(value = "weight", required = true)
        public double weight;

        /** The environmental impact the criterion stands for in this category. */
        @JsonProperty(value = "impact", required = true)
        public String impact;

        /** The real gap between the products on sale. */
        @JsonProperty(value = "real_gap", required = true)
        public String realGap;

        /** One figure behind the weight, with its unit. */
        @JsonProperty(value = "figure", required = true)
        public String figure;

        /** The sources, at least two above 0.45. */
        @JsonProperty(value = "sources", required = true)
        public List<Source> sources = new ArrayList<>();

        /** One sentence in French, ready to publish. */
        @JsonProperty(value = "public_sentence_fr", required = true)
        public String publicSentenceFr;

        /** The criteria that partly measure the same impact. */
        @JsonProperty(value = "overlaps_with", required = true)
        public List<String> overlapsWith = new ArrayList<>();
    }

    /** A page that supports a weight, with the exact sentence quoted from it. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Source {

        /** The address of the page, which must answer. */
        @JsonProperty(value = "url", required = true)
        public String url;

        /** The page title. */
        @JsonProperty(value = "title", required = true)
        public String title;

        /** A sentence copied word for word from the page. */
        @JsonProperty(value = "quote", required = true)
        public String quote;

        /** The CELEX number of an EU text (32019R2016), else an empty string. */
        @JsonProperty(value = "celex", required = true)
        public String celex;
    }
}
