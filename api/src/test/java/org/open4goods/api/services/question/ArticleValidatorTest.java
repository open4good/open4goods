package org.open4goods.api.services.question;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.question.QuestionTestSupport.article;
import static org.open4goods.api.services.question.QuestionTestSupport.goodProducts;
import static org.open4goods.api.services.question.QuestionTestSupport.json;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.QuestionsOrchestratorProperties;

class ArticleValidatorTest {

    private static final LocalDate TODAY = LocalDate.parse("2026-11-28");
    private final ArticleValidator validator = new ArticleValidator(new QuestionTestSupport.FakeCatalog(),
            new QuestionsOrchestratorProperties().getMerchantHosts());

    private List<String> check(String articleJson) {
        return validator.validate(json(articleJson), TODAY);
    }

    @Test
    void validArticlePasses() {
        assertThat(check(article(goodProducts()))).isEmpty();
    }

    @Test
    void gtinWithoutActiveOfferIsRejected() {
        assertThat(check(article("[{\"gtin\":\"33333333\",\"why\":\"x\"}]"))).anyMatch(e -> e.contains("pas d'offre active"));
    }

    @Test
    void unratedAndUnknownGtinAreRejected() {
        assertThat(check(article("[{\"gtin\":\"44444444\",\"why\":\"x\"},{\"gtin\":\"99999999\",\"why\":\"y\"}]")))
                .anyMatch(e -> e.contains("pas d'ImpactScore noté")).anyMatch(e -> e.contains("n'existe pas"));
    }

    @Test
    void wrongRankingIsRejected() {
        String reversed = "[{\"gtin\":\"22222222\",\"why\":\"x\"},{\"gtin\":\"11111111\",\"why\":\"y\"}]";
        assertThat(check(article(reversed))).anyMatch(e -> e.contains("classement non conforme"));
        // By price, 22222222 (400) before 11111111 (500) is right.
        assertThat(check(article(reversed).replace("impact_score", "price"))).isEmpty();
    }

    @Test
    void merchantSourceIsRejected() {
        String bad = article(goodProducts()).replace("https://www.ademe.fr/guide", "https://www.amazon.fr/dp/B000");
        assertThat(check(bad)).anyMatch(e -> e.contains("URL marchande"));
    }

    @Test
    void urlInTextIsRejected() {
        String bad = article(goodProducts()).replace("Visez une capacité", "Voir https://www.darty.com/x pour une capacité");
        assertThat(check(bad)).anyMatch(e -> e.contains("aucun lien"));
    }

    @Test
    void productPriceInTextIsRejected() {
        String bad = article(goodProducts()).replace("8 à 9 kg suffisent.", "8 à 9 kg suffisent, comptez 499 € pour un bon modèle.");
        assertThat(check(bad)).anyMatch(e -> e.contains("montant en euros"));
    }

    @Test
    void figureWithoutDateOrToolIsRejected() {
        String bad = article(goodProducts()).replace("\"asOf\":\"2026-11-27\",\"tool\":\"get_category_stats\"", "\"asOf\":\"hier\",\"tool\":\"mon_calcul\"");
        assertThat(check(bad)).anyMatch(e -> e.contains("asOf")).anyMatch(e -> e.contains("tool"));
    }

    @Test
    void unknownCategoryOrSubcategoryIsRejected() {
        assertThat(check(article(goodProducts()).replace("front-loading", "sous-marin"))).anyMatch(e -> e.contains("sous-catégorie inconnue"));
        assertThat(check(article(goodProducts()).replace("\"washing-machine\",\"subcategoryId\"", "\"voitures\",\"subcategoryId\"")))
                .anyMatch(e -> e.contains("catégorie inconnue"));
    }

    @Test
    void schemaViolationsAreReported() {
        assertThat(check("{\"title\":\"x\"}")).isNotEmpty();
        assertThat(check(article(goodProducts()).replace("\"sources\":[{\"title\":\"Guide de l'ADEME\",\"url\":\"https://www.ademe.fr/guide\"}]", "\"sources\":[]")))
                .anyMatch(e -> e.startsWith("sources"));
        assertThat(validator.validate(null, TODAY)).isNotEmpty();
    }
}
