package org.open4goods.api.services.aggregation.services.realtime.parser;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.aggregation.services.realtime.parser.WarrantyParser;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalConfig.WarrantyParserConfig;
import org.open4goods.model.vertical.VerticalConfig.ParsersConfig;
import org.open4goods.model.exceptions.ParseException;

class WarrantyParserTest {

    private final WarrantyParser parser = new WarrantyParser();

    @Test
    void parseExplicitYears() throws ParseException {
        VerticalConfig vc = createConfig(0, 10);

        assertThat(parser.parse("2 ans", null, vc)).isEqualTo("2");
        assertThat(parser.parse("5 years", null, vc)).isEqualTo("5");
        assertThat(parser.parse("1 an", null, vc)).isEqualTo("1");
    }

    @Test
    void parseExplicitMonths() throws ParseException {
        VerticalConfig vc = createConfig(0, 10);

        assertThat(parser.parse("24 months", null, vc)).isEqualTo("2");
        assertThat(parser.parse("6 mois", null, vc)).isEqualTo("0.5");
        assertThat(parser.parse("12 mois", null, vc)).isEqualTo("1");
    }

    @Test
    void parseImplicit() throws ParseException {
        VerticalConfig vc = createConfig(0, 10);

        // "2" -> 2 years
        assertThat(parser.parse("2", null, vc)).isEqualTo("2");
        
        // "24" -> 24 years is out of range, so 24 months? -> 2 years
        assertThat(parser.parse("24", null, vc)).isEqualTo("2");
        
        // "50" -> 50 years (out), 50 months -> 4.17 years (in)
        assertThat(parser.parse("50", null, vc)).isEqualTo("4.17");
    }

    @Test
    void outOfBounds() throws ParseException {
        VerticalConfig vc = createConfig(0, 5);

        // 10 years -> out
        assertThat(parser.parse("10 ans", null, vc)).isNull();
        
        // 100 months -> 8.33 years -> out
        assertThat(parser.parse("100 mois", null, vc)).isNull();
    }

    @Test
    void ignoresKnownNonWarrantyPlaceholders() throws ParseException {
        VerticalConfig vc = createConfig(0, 10);

        assertThat(parser.parse("(donnée non spécifiée)", null, vc)).isNull();
        assertThat(parser.parse("EUR", null, vc)).isNull();
    }
    
    @Test
    void keepsDecimalPoint() throws ParseException {
        VerticalConfig vc = createConfig(0, 10);

        // GOU-2275: the decimal point used to become a space, so "1.5 ans" gave 5 years.
        assertThat(parser.parse("1.5 ans", null, vc)).isEqualTo("1.5");
        assertThat(parser.parse("2.5 years", null, vc)).isEqualTo("2.5");
        assertThat(parser.parse("1.5", null, vc)).isEqualTo("1.5");
    }

    @Test
    void parsesDecimalCommaAndMonths() throws ParseException {
        VerticalConfig vc = createConfig(0, 10);

        assertThat(parser.parse("2,5 ans", null, vc)).isEqualTo("2.5");
        assertThat(parser.parse("24 mois", null, vc)).isEqualTo("2");
        assertThat(parser.parse("18 mois", null, vc)).isEqualTo("1.5");
    }

    @Test
    void stillStripsPointsOutsideNumbers() throws ParseException {
        VerticalConfig vc = createConfig(0, 10);

        assertThat(parser.parse("Garantie 2 ans.", null, vc)).isEqualTo("2");
        assertThat(parser.parse("2 ans p.m.o.", null, vc)).isEqualTo("2");
        assertThat(parser.parse("n/a", null, vc)).isNull();
    }

    @Test
    void productAttributePathKeepsDecimals() throws ParseException {
        VerticalConfig vc = createConfig(0, 10);

        ProductAttribute attribute = new ProductAttribute();
        attribute.setName("WARRANTY");
        SourcedAttribute source = new SourcedAttribute();
        source.setName("WARRANTY");
        source.setDataSourcename("a");
        source.setValue("1.5 ans");
        attribute.addSourceAttribute(source);

        assertThat(parser.parse(attribute, null, vc)).isEqualTo("1.5");
    }

    @Test
    void eprelOnlyWhenPresentKeepsTheEprelWarranty() throws ParseException {
        VerticalConfig vc = createConfig(0.5, 10);
        vc.getParsers().getWarranty().setEprelOnlyWhenPresent(true);

        // EPREL sends months as a bare number: "12" is 1 year
        assertThat(parser.parse(attribute("fnac.com", "2 ans", "eprel", "12"), null, vc)).isEqualTo("1");
    }

    @Test
    void eprelOnlyWhenPresentWithoutEprelKeepsTheLongestWarranty() throws ParseException {
        VerticalConfig vc = createConfig(0.5, 10);
        vc.getParsers().getWarranty().setEprelOnlyWhenPresent(true);

        assertThat(parser.parse(attribute("fnac.com", "2 ans", "boulanger.com", "1 an"), null, vc)).isEqualTo("2");
        // An unreadable EPREL value is no EPREL warranty
        assertThat(parser.parse(attribute("fnac.com", "2 ans", "eprel", "n/a"), null, vc)).isEqualTo("2");
    }

    @Test
    void withoutEprelOnlyWhenPresentTheLongestWarrantyWins() throws ParseException {
        VerticalConfig vc = createConfig(0.5, 10);

        assertThat(parser.parse(attribute("fnac.com", "2 ans", "eprel", "12"), null, vc)).isEqualTo("2");
    }

    @Test
    void aFallbackSourceOnlyFillsAMissingWarranty() throws ParseException {
        VerticalConfig vc = createConfig(0.5, 10);
        vc.getParsers().getWarranty().setFallbackDatasources(List.of("icecat.biz"));

        assertThat(parser.parse(attribute("icecat.biz", "2"), null, vc)).isEqualTo("2");
        // EPREL and the merchants keep their warranty, shorter or longer
        assertThat(parser.parse(attribute("eprel", "12", "icecat.biz", "2"), null, vc)).isEqualTo("1");
        assertThat(parser.parse(attribute("icecat.biz", "2", "fnac.com", "3 ans"), null, vc)).isEqualTo("3");
        // An unreadable value is no warranty: Icecat fills it
        assertThat(parser.parse(attribute("fnac.com", "n/a", "icecat.biz", "2"), null, vc)).isEqualTo("2");
    }

    @Test
    void aFallbackWarrantyAboveItsLimitIsLeftOut() throws ParseException {
        VerticalConfig vc = createConfig(0.5, 10);
        vc.getParsers().getWarranty().setFallbackDatasources(List.of("icecat.biz"));
        vc.getParsers().getWarranty().setFallbackMaxYears(5.0);

        assertThat(parser.parse(attribute("icecat.biz", "10"), null, vc)).isNull();
        assertThat(parser.parse(attribute("icecat.biz", "5"), null, vc)).isEqualTo("5");
        // the limit is the one of the fallback source only
        assertThat(parser.parse(attribute("fnac.com", "10 ans"), null, vc)).isEqualTo("10");
    }

    /** One WARRANTY attribute with a source per (datasource, value) pair. */
    private static ProductAttribute attribute(String... datasourceAndValues) {
        ProductAttribute attribute = new ProductAttribute();
        attribute.setName("WARRANTY");
        Set<SourcedAttribute> sources = new LinkedHashSet<>();
        for (int i = 0; i < datasourceAndValues.length; i += 2) {
            SourcedAttribute source = new SourcedAttribute();
            source.setName("WARRANTY");
            source.setDataSourcename(datasourceAndValues[i]);
            source.setValue(datasourceAndValues[i + 1]);
            sources.add(source);
        }
        attribute.setSource(sources);
        return attribute;
    }

    private VerticalConfig createConfig(double min, double max) {
        VerticalConfig vc = new VerticalConfig();
        ParsersConfig pc = new ParsersConfig();
        WarrantyParserConfig wpc = new WarrantyParserConfig();
        wpc.setMinYears((double)min);
        wpc.setMaxYears((double)max);
        pc.setWarranty(wpc);
        vc.setParsers(pc);
        return vc;
    }
}
