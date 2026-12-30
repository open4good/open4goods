package org.open4goods.api.services.aggregation.services.realtime.parser;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.exceptions.ParseException;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalConfig.WeightParserConfig;
import org.open4goods.model.vertical.VerticalConfig.ParsersConfig;


class WeightParserTest {

    private final WeightParser parser = new WeightParser();

    @Test
    void parseExplicitUnits() throws ParseException {
        VerticalConfig vc = new VerticalConfig(); // defaults from _default.yml simulated
        vc.setParsers(new ParsersConfig());
        vc.getParsers().getWeight().setMinKg(0.001);
        vc.getParsers().getWeight().setMaxKg(2000.0);

        assertThat(parser.parse("10 kg", null, vc)).isEqualTo("10");
        assertThat(parser.parse("500g", null, vc)).isEqualTo("0.5");
        assertThat(parser.parse("2.5 lbs", null, vc)).isEqualTo("1.133981"); // ~1.134 kg (no trailing zeros usually unless it rounds up to .000)
    }

    @Test
    void parseCompoundUnits() throws ParseException {
        VerticalConfig vc = new VerticalConfig();
        vc.setParsers(new ParsersConfig());
        vc.getParsers().getWeight().setMinKg(0.001);
        vc.getParsers().getWeight().setMaxKg(2000.0);

        assertThat(parser.parse("1 kg 500 g", null, vc)).isEqualTo("1.5");
    }

    @Test
    void parseImplicitUnitsWithVerticalDefaults() throws ParseException {
        VerticalConfig tvConfig = new VerticalConfig();
        ParsersConfig pc = new ParsersConfig();
        WeightParserConfig wpc = new WeightParserConfig();
        wpc.setMinKg(0.1);
        wpc.setMaxKg(200.0); // TV range
        pc.setWeight(wpc);
        tvConfig.setParsers(pc);

        // "55" -> strongly inferred as kg for TV (55kg is plausible, 55g is not)
        // actually 55g = 0.055kg which is < minKg (0.1), so 55g is penalized.
        // 55kg is in range.
        assertThat(parser.parse("55", null, tvConfig)).isEqualTo("55");

        // "20000" -> 20000kg is out of bounds. 20000g = 20kg is in range.
        assertThat(parser.parse("20000", null, tvConfig)).isEqualTo("20");
    }

    @Test
    void rejectionOutOfBounds() throws ParseException {
        VerticalConfig strictConfig = new VerticalConfig();
        ParsersConfig pc = new ParsersConfig();
        WeightParserConfig wpc = new WeightParserConfig();
        wpc.setMinKg(1.0);
        wpc.setMaxKg(10.0);
        pc.setWeight(wpc);
        strictConfig.setParsers(pc);

        // 100 kg is > 5x max (50kg), so it should be rejected by safety check
        assertThat(parser.parse("100 kg", null, strictConfig)).isNull();
        
        // 12 kg is slightly out of bounds but < 5x max. 
        assertThat(parser.parse("12 kg", null, strictConfig)).isNotNull();
    }
    
    @Test
    void valueWithoutUnitIsReadAsKilograms() throws ParseException {
        VerticalConfig vc = new VerticalConfig();
        vc.setParsers(new ParsersConfig());
        vc.getParsers().getWeight().setMinKg(0.001);
        vc.getParsers().getWeight().setMaxKg(2000.0);

        assertThat(parser.parse("100", null, vc)).isEqualTo("100"); // assumes kg
    }

    @Test
    void parseWithSpaceAfterComma() throws ParseException {
        VerticalConfig vc = new VerticalConfig();
        vc.setParsers(new ParsersConfig());
        vc.getParsers().getWeight().setMinKg(0.001);
        vc.getParsers().getWeight().setMaxKg(2000.0);

        assertThat(parser.parse("43, 1 KG", null, vc)).isEqualTo("43.1");
        assertThat(parser.parse("43 ,1 KG", null, vc)).isEqualTo("43.1");
        assertThat(parser.parse("43 , 1 KG", null, vc)).isEqualTo("43.1");
    }

    @Test
    void parenthesisedEquivalentIsNotAdded() throws ParseException {
        VerticalConfig vc = defaultRangeConfig();

        // GOU-2275: "3.5 kg (3500 g)" used to give 7 kg (first kg + first g).
        assertThat(parser.parse("3.5 kg (3500 g)", null, vc)).isEqualTo("3.5");
        assertThat(parser.parse("3500 g (3.5 kg)", null, vc)).isEqualTo("3.5");
    }

    @Test
    void trueCompoundIsAdded() throws ParseException {
        VerticalConfig vc = defaultRangeConfig();

        assertThat(parser.parse("1 kg 250 g", null, vc)).isEqualTo("1.25");
        assertThat(parser.parse("1kg250g", null, vc)).isEqualTo("1.25");
    }

    @Test
    void secondValueOfSameMagnitudeIsNotAdded() throws ParseException {
        VerticalConfig vc = defaultRangeConfig();

        // Not a compound: the gram part is not below 1000, or both parts are in kg. The first explicit value wins.
        assertThat(parser.parse("1 kg 1500 g", null, vc)).isEqualTo("1");
        assertThat(parser.parse("3 kg 2 kg", null, vc)).isEqualTo("3");
        assertThat(parser.parse("12 kg brut, 10 kg net", null, vc)).isEqualTo("12");
    }

    @Test
    void thousandsGroupsAreJoined() throws ParseException {
        VerticalConfig vc = defaultRangeConfig();

        // GOU-2275: "1 200 g" used to give 0.2 kg (only "200 g" was read).
        assertThat(parser.parse("1 200 g", null, vc)).isEqualTo("1.2");
        assertThat(parser.parse("1\u00A0200 g", null, vc)).isEqualTo("1.2");
        assertThat(parser.parse("1\u202F200 g", null, vc)).isEqualTo("1.2");
        assertThat(parser.parse("1\u2009200 g", null, vc)).isEqualTo("1.2");
        assertThat(parser.parse("1 200,5 g", null, vc)).isEqualTo("1.2005");
        assertThat(parser.parse("5 000 kg", null, vc)).isEqualTo("5000");
    }

    @Test
    void rangeIsRejected() throws ParseException {
        VerticalConfig vc = defaultRangeConfig();

        // GOU-2275: "10-12 kg" used to give -12 kg. A range is not a single weight: it is rejected.
        assertThat(parser.parse("10-12 kg", null, vc)).isNull();
        assertThat(parser.parse("10 - 12 kg", null, vc)).isNull();
        assertThat(parser.parse("10\u201312 kg", null, vc)).isNull();
        assertThat(parser.parse("10-12", null, vc)).isNull();
        // A dash between digits anywhere rejects the whole value, even next to a valid weight.
        assertThat(parser.parse("45 kg, 60-85-60 cm", null, vc)).isNull();
        assertThat(parser.parse("45 kg (réf. WM-1234)", null, vc)).isNull();
    }

    @Test
    void writtenWeightClassIsRejected() throws ParseException {
        // GOU-2707: Rakuten's "TRANCHE DE POIDS" ("70 à 100 kg", "+ de 100 kg") gave 100 kg washing machines.
        VerticalConfig washingMachine = new VerticalConfig();
        washingMachine.setParsers(new ParsersConfig());
        washingMachine.getParsers().getWeight().setMinKg(30.0);
        washingMachine.getParsers().getWeight().setMaxKg(150.0);

        assertThat(parser.parse("70 à 100 kg", null, washingMachine)).isNull();
        assertThat(parser.parse("15 kg à 30 kg", null, washingMachine)).isNull();
        assertThat(parser.parse("+ de 100 kg", null, washingMachine)).isNull();
        assertThat(parser.parse("plus de 100 kg", null, washingMachine)).isNull();
        assertThat(parser.parse("Moins de 50 kg", null, washingMachine)).isNull();
        assertThat(parser.parse("> 50 kg", null, washingMachine)).isNull();
        // A measured weight is still read.
        assertThat(parser.parse("68,5 kg", null, washingMachine)).isEqualTo("68.5");
        assertThat(parser.parse("68 kg (à vide)", null, washingMachine)).isEqualTo("68");
    }

    @Test
    void negativeOrZeroWeightIsRejected() throws ParseException {
        VerticalConfig vc = defaultRangeConfig();

        assertThat(parser.parse("-5 kg", null, vc)).isNull();
        assertThat(parser.parse("-5", null, vc)).isNull();
        assertThat(parser.parse("\u22125 kg", null, vc)).isNull();
        assertThat(parser.parse("0 kg", null, vc)).isNull();
        assertThat(parser.parse("0 g", null, vc)).isNull();
        assertThat(parser.parse("0.1 mg", null, vc)).isNull();
    }

    @Test
    void productAttributePathRejectsRangesAndNegatives() throws ParseException {
        VerticalConfig vc = defaultRangeConfig();

        ProductAttribute onlyInvalid = attribute("WEIGHT", "a:10-12 kg", "b:-5 kg", "c:0 kg");
        assertThat(parser.parse(onlyInvalid, null, vc)).isNull();

        ProductAttribute mixed = attribute("WEIGHT", "a:10-12 kg", "b:-5 kg", "c:1 200 g");
        assertThat(parser.parse(mixed, null, vc)).isEqualTo("1.2");
        assertThat(parser.parse(attribute("WEIGHT", "a:3.5 kg (3500 g)"), null, vc)).isEqualTo("3.5");
        assertThat(parser.parse(attribute("WEIGHT", "a:1 200 g"), null, vc)).isEqualTo("1.2");
    }

    @Test
    void belowLowerBoundIsRejected() throws ParseException {
        VerticalConfig tv = new VerticalConfig();
        tv.setParsers(new ParsersConfig());
        tv.getParsers().getWeight().setMinKg(1.0);
        tv.getParsers().getWeight().setMaxKg(100.0);

        assertThat(parser.parse("1.200 g", null, tv)).isNull();
        assertThat(parser.parse("0 à 100 g", null, tv)).isNull();
        assertThat(parser.parse("0.1", null, tv)).isNull();
        assertThat(parser.parse("a:0.1 kg", null, tv)).isNull();
        assertThat(parser.parse("1 200 g", null, tv)).isEqualTo("1.2");
        assertThat(parser.parse("8.5 kg", null, tv)).isEqualTo("8.5");

        VerticalConfig phone = new VerticalConfig();
        phone.setParsers(new ParsersConfig());
        phone.getParsers().getWeight().setMinKg(0.08);
        phone.getParsers().getWeight().setMaxKg(0.6);
        assertThat(parser.parse("0.1 kg", null, phone)).isEqualTo("0.1");
        assertThat(parser.parse("100 g", null, phone)).isEqualTo("0.1");
    }

    @Test
    void poundsAndOuncesAreNeverDeduced() throws ParseException {
        // GOU-5655: values sent without a unit, with the plausible range of their category.
        VerticalConfig washingMachine = rangeConfig(20.0, 130.0);
        VerticalConfig refrigerator = rangeConfig(10.0, 250.0);
        VerticalConfig freezer = rangeConfig(10.0, 160.0);
        VerticalConfig smartphone = rangeConfig(0.08, 0.6);

        assertThat(parser.parse("152.8", null, washingMachine)).isNull(); // was 69.3 kg (pounds)
        assertThat(parser.parse("154", null, washingMachine)).isNull(); // was 69.9 kg (pounds)
        assertThat(parser.parse("1116", null, refrigerator)).isNull(); // was 31.6 kg (ounces)
        assertThat(parser.parse("3100", null, freezer)).isNull(); // was 87.9 kg (ounces)
        assertThat(parser.parse("1.32", null, smartphone)).isNull(); // was 0.599 kg (pounds)

        // A written pound or ounce is still read, and metric units are still deduced.
        assertThat(parser.parse("152.8 lbs", null, washingMachine)).isEqualTo("69.308914");
        assertThat(parser.parse("16 oz", null, smartphone)).isEqualTo("0.453592");
        assertThat(parser.parse("68.5", null, washingMachine)).isEqualTo("68.5");
        assertThat(parser.parse("68500", null, washingMachine)).isEqualTo("68.5");
        assertThat(parser.parse("180", null, smartphone)).isEqualTo("0.18");
        assertThat(parser.parse("180000", null, smartphone)).isEqualTo("0.18");
    }

    @Test
    void anotherSourceReplacesAValueThatFitsOnlyAsOunces() throws ParseException {
        // Freezer 4016803094494 (GOU-5655): Icecat's 3100 was read as ounces (87.9 kg) and won over Boulanger's 31.
        VerticalConfig freezer = rangeConfig(10.0, 160.0);

        assertThat(parser.parse(attribute("WEIGHT", "icecat:3100", "boulanger:31.0"), null, freezer)).isEqualTo("31");
        assertThat(parser.parse(attribute("WEIGHT", "boulanger:31.0", "icecat:3100"), null, freezer)).isEqualTo("31");
        assertThat(parser.parse(attribute("WEIGHT", "icecat:3100"), null, freezer)).isNull();
    }

    private VerticalConfig rangeConfig(double minKg, double maxKg) {
        VerticalConfig vc = new VerticalConfig();
        vc.setParsers(new ParsersConfig());
        vc.getParsers().getWeight().setMinKg(minKg);
        vc.getParsers().getWeight().setMaxKg(maxKg);
        return vc;
    }

    private VerticalConfig defaultRangeConfig() {
        VerticalConfig vc = new VerticalConfig();
        vc.setParsers(new ParsersConfig());
        vc.getParsers().getWeight().setMinKg(0.001);
        vc.getParsers().getWeight().setMaxKg(2000.0);
        return vc;
    }

    /**
     * Builds an attribute from {@code datasource:value} pairs.
     */
    private ProductAttribute attribute(String name, String... sourcedValues) {
        ProductAttribute attribute = new ProductAttribute();
        attribute.setName(name);
        for (String sourcedValue : sourcedValues) {
            String[] parts = sourcedValue.split(":", 2);
            SourcedAttribute source = new SourcedAttribute();
            source.setName(name);
            source.setDataSourcename(parts[0]);
            source.setValue(parts[1]);
            attribute.addSourceAttribute(source);
        }
        return attribute;
    }
}
