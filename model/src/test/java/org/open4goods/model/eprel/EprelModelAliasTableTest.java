package org.open4goods.model.eprel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class EprelModelAliasTableTest {

    private static EprelModelAliasTable table() {
        EprelModelAliasTable table = new EprelModelAliasTable();
        table.setBrand("APPLE");
        table.setModels(List.of(
                new EprelModelAlias("A3090", List.of("A2846"), List.of("iPhone 15"), null),
                new EprelModelAlias("A3094", List.of("A2847"), List.of("iPhone 15 Plus"), List.of("MU163")),
                new EprelModelAlias("A3102", null, List.of("iPhone 15 Pro"), null),
                new EprelModelAlias("A3409", null, List.of("iPhone 16e"), null)));
        return table;
    }

    @Test
    void longestCommercialNameWins() {
        assertThat(table().resolveEprelModel("Apple", List.of("Apple iPhone 15 Plus 6Go/128Go - Noir")))
                .contains("A3094");
        assertThat(table().resolveEprelModel("APPLE", List.of("Apple iPhone 15 Pro 256 Go Titane"))).contains("A3102");
        assertThat(table().resolveEprelModel("APPLE", List.of("iPhone 15 128 Go Rose"))).contains("A3090");
    }

    @Test
    void gluedAndSuffixedNamesAreSplit() {
        assertThat(table().resolveEprelModel("APPLE", List.of("IPHONE15PLUS-128-BLK"))).contains("A3094");
        assertThat(table().resolveEprelModel("APPLE", List.of("Apple iPhone 16e 128 Go Blanc"))).contains("A3409");
        assertThat(table().resolveEprelModel("APPLE", List.of("Apple iPhone 16 E 128 Go Blanc"))).contains("A3409");
    }

    @Test
    void regulatoryNumbersAndPartNumbersResolve() {
        assertThat(table().resolveEprelModel("APPLE", List.of("A2847"))).contains("A3094");
        assertThat(table().resolveEprelModel("APPLE", List.of("MU163ZD/A"))).contains("A3094");
        assertThat(table().resolveEprelModel("APPLE", List.of("mu163sx/a"))).contains("A3094");
        // a part-number base must be the whole base, not a prefix of another code
        assertThat(table().resolveEprelModel("APPLE", List.of("MU1630ZD/A"))).isEmpty();
    }

    @Test
    void otherBrandsAndAccessoriesAreIgnored() {
        assertThat(table().resolveEprelModel("Samsung", List.of("iPhone 15 Plus"))).isEmpty();
        assertThat(table().resolveEprelModel(null, List.of("iPhone 15 Plus"))).isEmpty();
        assertThat(table().resolveEprelModel("APPLE", List.of("Coque pour iPhone 15 Plus"))).isEmpty();
        assertThat(table().resolveEprelModel("APPLE", List.of("Case compatible iPhone 15"))).isEmpty();
        assertThat(table().resolveEprelModel("APPLE", List.of("Coque pour Apple iPhone 15 Plus"))).isEmpty();
        assertThat(table().resolveEprelModel("APPLE", List.of("Apple iPhone 11 128 Go"))).isEmpty();
    }

    @Test
    void strictMajorityIsRequired() {
        assertThat(table().resolveEprelModel("APPLE",
                List.of("Apple iPhone 15 128 Go", "iPhone 15 - Noir", "iPhone 15 Plus 128 Go", "MHDQ3F/A")))
                .contains("A3090");
        assertThat(table().resolveEprelModel("APPLE", List.of("Apple iPhone 15 128 Go", "iPhone 15 Plus 128 Go")))
                .isEmpty();
    }

    /** GOU-4685: a {@code +} glued to the model token is "Plus", a {@code +} between capacities is not. */
    @Test
    void gluedPlusMeansPlus() {
        EprelModelAliasTable samsung = new EprelModelAliasTable();
        samsung.setBrand("SAMSUNG");
        samsung.setModels(List.of(
                new EprelModelAlias("SM-S931B/DS", null, List.of("Galaxy S25"), null),
                new EprelModelAlias("SM-S936B/DS", null, List.of("Galaxy S25 Plus"), null)));
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("Samsung Galaxy S25+ 256 Go Bleu"))).contains("SM-S936B/DS");
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("Galaxy S25+"))).contains("SM-S936B/DS");
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("Galaxy S25 Plus 512Go"))).contains("SM-S936B/DS");
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("Galaxy S25 12+256Go Noir"))).contains("SM-S931B/DS");
        assertThat(EprelModelAliasTable.words("Galaxy A16 4+128Go")).isEqualTo("galaxy a 16 4 128 go");
    }

    /** GOU-4854: a code is contradicted when two titles or more vote and all name another model. */
    @Test
    void unanimousTitlesContradictTheCodeOfAnotherModel() {
        List<String> plus = List.of("Apple iPhone 15 Plus 128 Go", "iPhone 15 Plus Noir", "Apple 128 Go");
        assertThat(table().contradictedCodes("APPLE", plus, List.of("A3090", "a2846", "A3094", "A2847", "MU999")))
                .containsExactly("A3090", "a2846");
        assertThat(table().contradictedCodes("SAMSUNG", plus, List.of("A3090"))).isEmpty();
        assertThat(table().contradictedCodes("APPLE", List.of("iPhone 15 Plus Noir", "Apple 128 Go"), List.of("A3090")))
                .as("one vote").isEmpty();
        assertThat(table().contradictedCodes("APPLE", List.of("iPhone 15 Plus", "iPhone 15 Plus Noir", "iPhone 15"),
                List.of("A3090"))).as("diverging title").isEmpty();
        assertThat(table().contradictedCodes("APPLE", List.of("iPhone 15", "iPhone 15 Noir"), List.of("MU163ZD/A")))
                .as("part number").isEmpty();
        assertThat(xiaomi().contradictedCodes("XIAOMI", List.of("Redmi Note 14 Pro 5G", "Redmi Note 14 Pro 5G Noir",
                "Redmi Note 14 Pro"), List.of("24115RA8EG"))).as("ambiguous title").isEmpty();
    }

    /** GOU-4854: "(Gen.6)" and "(Gen.6+)" share one compact code, which the titles of either do not contradict. */
    @Test
    void codeSharedByTwoModelsIsNotContradicted() {
        EprelModelAliasTable fairphone = new EprelModelAliasTable();
        fairphone.setBrand("FAIRPHONE");
        fairphone.setModels(List.of(
                new EprelModelAlias("The Fairphone (Gen.6) Model: FP6", null, List.of("Fairphone 6"), null),
                new EprelModelAlias("The Fairphone (Gen.6+) Model: FP6", null, List.of("Fairphone 6+"), null)));
        assertThat(fairphone.contradictedCodes("FAIRPHONE", List.of("Fairphone 6+ 256 Go", "Fairphone 6+ Noir"),
                List.of("THE FAIRPHONE (GEN.6+) MODEL: FP6"))).isEmpty();
    }

    private static EprelModelAliasTable xiaomi() {
        EprelModelAliasTable xiaomi = new EprelModelAliasTable();
        xiaomi.setBrand("XIAOMI");
        xiaomi.setOtherBrands(List.of("REDMI", "POCO"));
        xiaomi.setModels(List.of(
                new EprelModelAlias("24129PN74G", null, List.of("Xiaomi 15"), null),
                new EprelModelAlias("24090RA29G", null, List.of("Redmi Note 14 Pro 5G"), null),
                new EprelModelAlias("24115RA8EG", null, List.of("Redmi Note 14 Pro Plus"), null),
                new EprelModelAlias(null, null, List.of("Redmi Note 14 Pro", "Redmi 15C"), null)));
        return xiaomi;
    }

    /** GOU-4693: the table applies to its brand and to its other brands only. */
    @Test
    void otherBrandsShareTheTable() {
        assertThat(xiaomi().resolveEprelModel("Xiaomi", List.of("Redmi Note 14 Pro 5G 256 Go"))).contains("24090RA29G");
        assertThat(xiaomi().resolveEprelModel("REDMI", List.of("Redmi Note 14 Pro 5G 256 Go"))).contains("24090RA29G");
        assertThat(xiaomi().resolveEprelModel("Poco", List.of("Redmi Note 14 Pro 5G 256 Go"))).contains("24090RA29G");
        assertThat(xiaomi().resolveEprelModel("SAMSUNG", List.of("Redmi Note 14 Pro 5G 256 Go"))).isEmpty();
        assertThat(xiaomi().resolveEprelModel(null, List.of("Redmi Note 14 Pro 5G 256 Go"))).isEmpty();
    }

    /**
     * GOU-4693: a name listed without EPREL model never wins, does not fall back on a shorter name, and votes
     * against a single wrong title.
     */
    @Test
    void ambiguousNamesNeverWinAndSplitTheVotes() {
        assertThat(xiaomi().resolveEprelModel("XIAOMI", List.of("Xiaomi Redmi Note 14 Pro 256 Go Noir"))).isEmpty();
        assertThat(xiaomi().resolveEprelModel("XIAOMI", List.of("Smartphone Xiaomi 15 noir 6.9 pouces",
                "Xiaomi Redmi 15C 256 Go noir", "Redmi 15C 6,9 256 Go"))).isEmpty();
        assertThat(xiaomi().resolveEprelModel("XIAOMI", List.of("Redmi Note 14 Pro 5G 256 Go",
                "Redmi Note 14 Pro 5G Noir", "Redmi Note 14 Pro Noir"))).contains("24090RA29G");
    }

    /** GOU-4693: a {@code +} after a word is "Plus", so a "Pro+ 5G" is never read as the "Pro 5G". */
    @Test
    void plusAfterAWordMeansPlus() {
        assertThat(xiaomi().resolveEprelModel("XIAOMI", List.of("Xiaomi Redmi Note 14 Pro+ 5G 512Go Violet")))
                .contains("24115RA8EG");
        assertThat(xiaomi().resolveEprelModel("XIAOMI", List.of("Redmi Note 14 Pro + 5G 256 Go")))
                .contains("24115RA8EG");
        assertThat(xiaomi().resolveEprelModel("XIAOMI", List.of("Xiaomi Redmi Note 14 Pro+ 256-8-5G Black")))
                .contains("24115RA8EG");
        assertThat(xiaomi().resolveEprelModel("XIAOMI", List.of("Smartphone Redmi Note 14 Pro\uFF0B 12Go/256Go")))
                .contains("24115RA8EG");
        assertThat(xiaomi().resolveEprelModel("XIAOMI", List.of("Redmi Note 14 Pro 5G 8+256 Go")))
                .contains("24090RA29G");
        assertThat(EprelModelAliasTable.words("Redmi Note 14 Pro 5G 12+512Go")).isEqualTo("redmi note 14 pro 5 g 12 512 go");
    }

    /**
     * GOU-4694: a {@code +} glued to a number that follows a space or a dot is "Plus" too, so the Fairphone 6+ is
     * never read as the Fairphone 6; a capacity keeps its separator.
     */
    @Test
    void plusAfterANumberMeansPlus() {
        assertThat(EprelModelAliasTable.words("Smartphone Fairphone 6+ 6,31\" 5G")).isEqualTo(
                "smartphone fairphone 6 plus 6 31 5 g");
        assertThat(EprelModelAliasTable.words("Le Fairphone (Gen. 6+)")).isEqualTo("le fairphone gen 6 plus");
        assertThat(EprelModelAliasTable.words("realme 12+ 5G")).isEqualTo("realme 12 plus 5 g");
        assertThat(EprelModelAliasTable.words("Smartphone Nothing Phone (4a) Pro Black 12+256GB")).isEqualTo(
                "smartphone nothing phone 4 a pro black 12 256 gb");
        assertThat(EprelModelAliasTable.words("Honor X5c Plus Dual SIM 4+256GB")).isEqualTo(
                "honor x 5 c plus dual sim 4 256 gb");
    }

    /** GOU-4694: a listed GTIN is excluded with or without leading zeros, an absent one never is. */
    @Test
    void excludedGtinsIgnoreLeadingZeros() {
        EprelModelAliasTable table = new EprelModelAliasTable();
        assertThat(table.excludes("9331522024887")).isFalse();

        table.setExcludedGtins(List.of("9331522024887", "0190997043644"));

        assertThat(table.excludes("9331522024887")).isTrue();
        assertThat(table.excludes("09331522024887")).isTrue();
        assertThat(table.excludes("190997043644")).isTrue();
        assertThat(table.excludes("9331522024888")).isFalse();
        assertThat(table.excludes(null)).isFalse();
        assertThat(table.excludes("")).isFalse();
    }
}
