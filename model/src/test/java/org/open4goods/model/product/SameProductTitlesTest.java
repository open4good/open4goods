package org.open4goods.model.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.vertical.SameProductConfig;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * What the titles of a page say against it (GOU-5550): another model of the range, a bundle, two measures that differ.
 * The pairs are the beta pages that the rule of GOU-5502 joined wrongly (batch of 29/12/2026), with their real
 * titles.
 */
class SameProductTitlesTest {

	private static final long NOW = 1_795_000_000_000L;
	private static final Duration MAX_AGE = Duration.ofDays(2);

	/** Bundle terms of {@code oven.yml}. */
	private static final List<String> OVEN_TERMS = List.of("hotte", "table de cuisson", "plaque de cuisson",
			"plaque induction", "plaque a induction");

	// Title reading

	@ParameterizedTest(name = "{0} / {1} -> cites {2}, other model {3}")
	@CsvSource(delimiter = '|', textBlock = """
			TCL 85P8L                                     | 85P8K              | false | true
			Tv Miniled 85'' Tcl 85p8k Pro                 | 85P8K              | true  | false
			LG OLED evo AI OLED65C61LA TV                 | OLED55C61LA        | false | true
			LG OLED evo AI OLED55C61LA TV                 | OLED55C61LA        | true  | false
			TV OLED 55C6 55 pouces 4K UHD 120Hz HDR10     | OLED55C61LA        | true  | false
			Lg – Tv Oled 65 Pouces 4k                     | OLED55C61LA        | false | false
			TV LG OLED evo OLED83G6 4K AI Smart TV 210 cm | OLED83G64LW        | true  | false
			Samsung - Tv Oled Tq65s95d Ai Tv              | TQ65S95DAT         | true  | false
			Congélateur coffre - OCEANIC - OCEACCF97W4    | OCEACCF97W4        | true  | false
			Téléviseur Samsung Hg75u700feuxen 75 Pouces   | HG75AU800EE        | false | true
			Samsung HG75AU800EEXXU                        | HG75AU800EE        | true  | false
			Lave-linge hublot ESSENTIEL B ELF814-3b       | ELF8142B7158448000 | false | true
			Lave linge hublot ELF814-2b 7158448000 8 kg   | ELF8142B7158448000 | true  | false
			Réfrigérateur combiné CATA CI-54177 ST        | CI54177NF          | false | false
			Réfrigérateur combiné CATA CI-54177 NF        | CI54177NF          | true  | false
			Lave-linge WFQP901414VM                       | WFQP901418VM       | false | true
			Lave-linge WFQP9014 Hisense                   | WFQP901418VM       | false | false
			""")
	void aTitleThatCitesAnotherModelOfTheRangeDoesNotCiteTheBaseModel(String title, String baseModel, boolean cites,
			boolean otherModel) {
		SameProductProof.TitleReading reading = SameProductProof.readTitle(title, baseModel, List.of());

		assertThat(reading.cites()).isEqualTo(cites);
		assertThat(reading.otherModel()).isEqualTo(otherModel);
		assertThat(reading.bundle()).isFalse();
	}

	@ParameterizedTest(name = "{0} -> bundle {1}")
	@CsvSource(delimiter = '|', textBlock = """
			Four électrique EH 6427 AD+KCT 97 FI La Perle encastrable rétro 73L 60 cm  | true
			Four électrique EH 6427 AD et KCT 97 FI                                    | true
			Four électrique EH 6427 AD + Plaque induction                              | true
			Cuisinière EH 6427 AD - Hotte aspirante 60 cm                              | true
			Cuisinière EH 6427 AD + hotte et table de cuisson                          | true
			Cuisinière EH 6427 AD+KCT 97 FI                                            | true
			Four EH 6427 AD + micro ondes                                              | false
			Four combiné micro-ondes encastrable EH 6427 AD 44 L                       | false
			Cuisinière EH 6427 AD plaque induction 4 zones                             | false
			Cuisiniere EH 6427 AD table de cuisson vitrocéramique                      | false
			Piano de cuisson EH 6427 AD plaque de cuisson gaz 5 feux                   | false
			Range cooker EH 6427 AD table de cuisson induction                         | false
			Four à encastrer - Kaiser - EH 6427 AD - 73L - Pyrolyse - Anthracite 60 cm | false
			Four EH 6427 AD + EH 6427 AD                                               | false
			Four EH 6427 AD + 2 grilles                                                | false
			Four EH 6427 AD et sa notice                                               | false
			Cuisinière EH 6427 AD avec table gaz 5 feux                                | false
			""")
	void aTitleThatSellsAnotherApplianceIsABundle(String title, boolean bundle) {
		List<List<String>> terms = OVEN_TERMS.stream().map(term -> List.of(term.toUpperCase().split("[ -]")))
				.toList();

		SameProductProof.TitleReading reading = SameProductProof.readTitle(title, "EH6427AD", terms);

		assertThat(reading.bundle()).isEqualTo(bundle);
		assertThat(reading.cites()).isTrue();
	}

	/**
	 * Electrolux KOFFP46H on the beta: a combined microwave oven is one appliance, not a lot. The first titles are the
	 * beta ones, the last one the usual wording of a combined oven. Its referential model, {@code KOFFP46H 949498277},
	 * is not cited by these titles: the test gives the model they cite.
	 */
	@Test
	void aCombinedMicrowaveOvenIsNotALot() {
		Product first = page(7_332_543_997_411L, "oven", "ELECTROLUX", "KOFFP46H",
				"Four micro-ondes encastrable ELECTROLUX KOFFP46H");
		Product second = page(7_333_394_113_166L, "oven", "ELECTROLUX", "KOFFP46H",
				"Four micro-ondes encastrable ELECTROLUX KOFFP46H", "Four chaleur tournante ELECTROLUX KOFFP46H",
				"Four combiné micro-ondes encastrable ELECTROLUX KOFFP46H 43 L");
		group("oven|ELECTROLUX|KOFFP46H", first, second);

		judge(vertical("oven"), first, second);

		assertJoined(first, second);
	}

	/** A range cooker that describes its own top is one appliance; with a hood it is still a lot. */
	@Test
	void aCookerThatDescribesItsTopIsNotALot() {
		Product induction = page(1L, "oven", "GURARI", "GCH E 913 X",
				"Cuisinière à induction - GURARI - GCH E 913 X - 90 cm - 5 zones - Acier inoxydable",
				"Cuisinière GCH E 913 X plaque induction 5 zones four 121 L");
		Product top = page(2L, "oven", "GURARI", "GCH E 913 X",
				"Cuisinière induction 90 cm GURARI GCH E 913 X inox table de cuisson induction 5 zones");
		Product withHood = page(3L, "oven", "GURARI", "GCH E 913 X",
				"Cuisinière induction 90 cm GURARI GCH E 913 X inox + hotte murale 90 cm inox GCH C 046 IS 9");
		group("oven|GURARI|GCHE913X", induction, top, withHood);

		judge(vertical("oven"), induction, top, withHood);

		assertJoined(induction, top);
		assertLot(withHood, induction);
	}

	/** The cross-page comparison reads both groups of a washer-dryer capacity: 9 kg agrees with 9/6 kg. */
	@Test
	void aWasherAgreesWithAWasherDryerPageOfTheSameCapacity() {
		Product washer = page(1L, "washing-machine", "HISENSE", "WFQP901418VM", "Lave-linge WFQP901418VM 9 kg");
		Product dryer = page(2L, "washing-machine", "HISENSE", "WFQP901418VM", "Lavante-séchante WFQP901418VM 9/6 kg");
		group("washing-machine|HISENSE|WFQP901418VM", washer, dryer);

		judge(vertical("washing-machine"), washer, dryer);

		assertJoined(washer, dryer);
	}

	@Test
	void aWasherDryerAgreesWithTheWasherCapacity() {
		Product first = page(1L, "washing-machine", "HISENSE", "WFQP901418VM", "Lavante-séchante WFQP901418VM 9 kg / 6 kg");
		Product second = page(2L, "washing-machine", "HISENSE", "WFQP901418VM", "Lave-linge WFQP901418VM 9 kg",
				"Lavante-séchante WFQP901418VM 9/6kg", "WFQP901418VM séchage 6 kg");
		group("washing-machine|HISENSE|WFQP901418VM", first, second);

		judge(vertical("washing-machine"), first, second);

		assertJoined(first, second);
	}

	/** Candy RPW5856BWMBC on the beta: one title gives the washing capacity, another the drying one. */
	@Test
	void theTitlesOfAWasherDryerGiveTwoCapacities() {
		Product first = page(1L, "washing-machine", "CANDY", "RPW5856BWMBC", "lave-linge séchant CANDY - 8 kg - RPW5856BWMBC/-S -",
				"Lave linge hublot RPW5856BWMBC/-S 5 kg 1451 tr/min 60 cm");
		Product second = page(2L, "washing-machine", "CANDY", "RPW5856BWMBC", "Candy RPW5856BWMBC 8 kg");
		group("washing-machine|CANDY|RPW5856BWMBC", first, second);

		judge(vertical("washing-machine"), first, second);

		assertJoined(first, second);
	}

	@Test
	void twoTitlesOfAPageWithMeasuresThatDifferLeaveItUnproven() {
		Product mixed = page(1L, "washing-machine", "HISENSE", "WFQP901418VM", "WFQP901418VM 9 kg",
				"Lave-linge WFQP901418VM 10 kg");
		Product other = page(2L, "washing-machine", "HISENSE", "WFQP901418VM", "WFQP901418VM 9 kg");
		group("washing-machine|HISENSE|WFQP901418VM", mixed, other);

		judge(vertical("washing-machine"), mixed, other);

		assertSeparate(mixed, Confidence.UNPROVEN);
		assertThat(mixed.getModelGroup().getEvidence()).contains(
				new Evidence(EvidenceKind.MEASURE, "KILOGRAMS", "10.0", "9.0", mixed.gtin()));
		assertSeparate(other, Confidence.CERTAIN);
	}

	// The pairs of the beta batch of 29/12/2026

	@Test
	void tclP8lIsNotTheP8k() {
		Product p8l = page(5_901_292_530_174L, "tv", "TCL", "85P8K",
				"Tcl P8l Tv 85p8l – Qd-mini Led 85, 4k Hdr, Google Tv, 144hz Vrr, Audio Onkyo 2.1",
				"Tcl P8l Tv 85p8l – Qd-mini Led 85 – 4k Hdr – Google Tv – 144hz Vrr – Audio Onkyo 2.1",
				"Tcl 85p8l - Tv Qd-miniled 85\" (215 Cm) - 4k Uhd 3840x2160 - 144 Hz - Dolby Vision - Google Tv - Audio Onkyo 2.1 - 4xhdmi - Wifi",
				"Tv Miniled 85'' Tcl 85p8k Pro",
				"Tv Tcl P8l 85p8l Qd\u2011mini Led 85\" 4k Uhd 144hz Vrr Onkyo 2.1 Noir",
				"TCL P8L 85P8L TV 2,16 m (85\") 4K Ultra HD Smart TV Wifi Noir 450 cd/m²", "85P8L", "TCL P8L 85P8L TV",
				"Tv Qd Mini-led 4k - 85p8l", "TV QLED Smart TV P8L 85P8L 85\" 4K Ultra HD Noir",
				"TV TCL QD-Mini LED 85P8L 4K avec Google TV",
				"Tcl – Tv Qled 4k 85 Pouces – Qd-mini Led – 3840 X 2160 Pixels – Ppi 3800 – Temps De Réponse 5,7 Ms – 85p8l",
				"TCL 85P8L",
				"TCL 85P8L - TV QD-MiniLED 85 (215 cm) - 4K UHD 3840x2160 - 144 Hz - Dolby Vision - Google TV - Audio Onkyo 2.1 - 4xHDMI - WiFi");
		Product p8k = page(5_901_292_525_866L, "tv", "TCL", "85P8K", "Tcl 85P8K", "TV 4K QLED 85'' (216 cm) 85P8K TCL",
				"Tcl Tv Qled 4k - 85p8k - Tcl",
				"Téléviseur TCL 85P8K QLED 4K Ultra HD 85 pouces Smart TV Google TV Wifi",
				"TCL P8K 85P8K TV 2,16 m (85\") 4K Ultra HD Smart TV Wifi Métallique 450 cd/m²", "85P8K",
				"TCL P8K 85P8K TV", "Téléviseur 85P8K QLED 4K Ultra HD 85 pouces Smart TV Google TV Wifi",
				"QLED UHD 144Hz 3700PPI Son ONKYO 2.1 DOLBY VISION/ATMOS - HDR10+ DT TCL - 85P8K");
		Product other = page(5_901_292_526_269L, "tv", "TCL", "85P8K",
				"Tcl – Tv Qled 4k 85 Pouces – Taux De Rafraîchissement 144 Hz – 4 Ports Hdmi 2.1 – Compatible Hdr Dolby Vision Et Freesync Premium Pro",
				"TCL P8K 85P8K TV 2,16 m (85\") 4K Ultra HD Smart TV Wifi Métallique 450 cd/m²", "85P8K",
				"TCL P8K 85P8K TV", "85p8k-tcl Tv Qled 216 Cm (85\") 4k Ultrahd Smart Tv Googletv Wifi",
				"Tcl – Tv Qled 85 Pouces 4k Ultra Hd – 3840 X 2160 Pixels – Ppi 3700 – Wifi – Smart Tv – 450 Cd/m²");
		group("tv|TCL|85P8K", p8l, p8k, other);

		judge(vertical("tv"), p8l, p8k, other);

		assertDoubt(p8l, SameProductProof.OTHER_MODEL);
		assertJoined(p8k, other);
	}

	@Test
	void lgOf65InchesIsNotThe55() {
		Product mixed = page(8_806_096_685_969L, "tv", "LG", "OLED55C61LA",
				"Lg Oled Evo Ai C6 Oled65c61la Tv Oled 65 Pouces 4k Smart Webos 120 Hz 4 Hdmi 2.1 Noir Parfait",
				"OLED65C61LA", "LG OLED evo AI OLED65C61LA TV",
				"LG OLED evo AI OLED65C61LA TV 165,1 cm (65\") 4K Ultra HD Smart TV Wifi Noir",
				"Lg – Tv Oled 65 Pouces 4k – Technologie Oled – Taux De Rafraîchissement 120 Hz – 4 Hdmi 2.1 – Compatible Hdr Dolby Vision",
				"TV OLED 55C6 55 pouces 4K UHD 120Hz HDR10", "Téléviseur Oled 4k Uhd 55 Pouces C6 Noir Lg Oled55c61la",
				"LG 55C6 - TV OLED 55 (139 cm) - 4K UHD 3840x2160 - 120Hz - HDR10 - Smart TV webOS - 4xHDMI - WiFi");
		Product oled55 = page(8_806_096_685_792L, "tv", "LG", "OLED55C61LA",
				"Téléviseur OLED 4K noir - LG - 55 pouces - 139 cm - 3840 x 2160 - 165 Hz - VRR - HDR10 HLG Dolby Vision - webOS",
				"Lg Oled Evo Ai Oled55c61la Tv 139,7 Cm (55\") 4k Ultra Hd Smart Tv Wifi Noir", "OLED55C61LA",
				"LG OLED evo AI OLED55C61LA TV",
				"LG OLED evo AI OLED55C61LA TV 139,7 cm (55\") 4K Ultra HD Smart TV Wifi Noir",
				"Téléviseur OLED 4K - LG - OLED evo C61LA - 55 (139 cm) - 165 Hz VRR - Dolby Vision HDR");
		group("tv|LG|OLED55C61LA", mixed, oled55);

		judge(vertical("tv"), mixed, oled55);

		assertDoubt(mixed, SameProductProof.OTHER_MODEL);
		assertThat(mixed.getModelGroup().getEvidence()).extracting(Evidence::name).contains("INCHES");
		assertSeparate(oled55, Confidence.CERTAIN);
	}

	@Test
	void samsungHg75u700IsNotTheHg75au800() {
		Product mixed = page(8_806_097_596_738L, "tv", "SAMSUNG", "HG75AU800EE",
				"Samsung HG75AU800EEXXU 75\" 4K Ultra HD Smart TV Wifi Noir", "HG75U700FEUXEN", "Samsung HG75AU800EEXXU",
				"HG75AU800EEXXU", "Samsung HG75AU800EEXXU 190,5 cm (75\") 4K Ultra HD Smart TV Wifi Noir",
				"Téléviseur Samsung Hg75u700feuxen 75 Pouces 4k Noir",
				"Téléviseur connecté Samsung HG75U700FEUXEN 75 pouces 4K");
		Product au800 = page(8_806_094_901_276L, "tv", "SAMSUNG", "HG75AU800EE",
				"Samsung HG75AU800EE - 75\" HAU8000 Series TV LCD rétro-éclairée par LED - Crystal UHD - hôtel / hospitalité - Smart TV - Tizen OS - 4K UHD (2160p) 3840 x 2160 - HDR - noir",
				"Samsung HAU8000", "75\" Hotel TV HAU8000 4K",
				"Samsung HAU8000 190,5 cm (75\") 4K Ultra HD Smart TV Noir 20 W",
				"Smart TV - Samsung - HG75AU800EE - 75 - Crystal UHD - LED - Tizen OS");
		group("tv|SAMSUNG|HG75AU800EE", mixed, au800);

		judge(vertical("tv"), mixed, au800);

		assertDoubt(mixed, SameProductProof.OTHER_MODEL);
		assertSeparate(au800, Confidence.CERTAIN);
	}

	@Test
	void essentielBElf8143bIsNotThe2b() {
		Product mixed = page(3_497_674_178_277L, "washing-machine", "ESSENTIELB", "ELF814-2B 7158448000",
				"Lave-linge hublot ESSENTIEL B ELF814-3b",
				"Lave linge hublot ESSENTIELB ELF814-2b 7158448000 8 kg 1400 tr/min 60 cm", "Essentiel b ELF814-3b - Blanc",
				"Lave linge hublot ELF814-2b 7158448000 8 kg 1400 tr/min 60 cm");
		Product elf2b = page(3_497_674_157_678L, "washing-machine", "ESSENTIELB", "ELF814-2B 7158448000",
				"Lave linge hublot essentiel b ELF814-2b 7158448000 8 kg 1400 tr/min 60 cm", "Essentiel b ELF814-2b - Blanc",
				"Lave-linge hublot ESSENTIEL B ELF814-2b");
		group("washing-machine|ESSENTIELB|ELF8142B7158448000", mixed, elf2b);

		judge(vertical("washing-machine"), mixed, elf2b);

		assertDoubt(mixed, SameProductProof.OTHER_MODEL);
		assertSeparate(elf2b, Confidence.CERTAIN);
	}

	@Test
	void cataCi54177StIsNotTheNf() {
		Product st = page(8_422_248_350_945L, "refrigerator", "CATAELECTRODOMESTICOSSL", "CI-54177 NF",
				"Réfrigérateur combiné CATA CI-54177 ST Intégré 249 L", "Refrigerateur combine cata blanc ventile (no frost)");
		Product nf = page(8_422_248_350_952L, "refrigerator", "CATAELECTRODOMESTICOSSL", "CI-54177 NF",
				"Réfrigérateur combiné CATA CI-54177 NF Intégré 241 L Blanc");
		group("refrigerator|CATAELECTRODOMESTICOSSL|CI54177NF", st, nf);

		judge(vertical("refrigerator"), st, nf);

		// "ST" may be a plain word: the title neither proves nor contradicts
		assertSeparate(st, Confidence.UNPROVEN);
		assertSeparate(nf, Confidence.CERTAIN);
	}

	@Test
	void gurariCookerAloneIsNotTheCookerWithAHood() {
		Product alone = page(9_506_256_493_210L, "oven", "GURARI", "GCH E 610 X",
				"Cuisinière à gaz - Gurari - GCH E 610 X - 60 cm - 60 L - 4 foyers à gaz",
				"Cuisinière à gaz - - GCH E 610 X - 60 cm - 60 L - 4 foyers à gaz",
				"Cuisinière gaz pose libre 90 cm GCH E 610 X en acier inoxydable 90 cm Range Coocker 60 L - 4 foyers à gaz",
				"Cuisinière gaz pose libre 90 cm Gurari GCH E 610 X en acier inoxydable 90 cm Range Coocker 60 L - 4 foyers à gaz",
				"Cuisinière gaz 60 cm GCH E 610 X inox . Cuisinière mixte four électrique . 4 feux . Four 60 L . Adaptateur wok . Classe A",
				"Cuisinière gaz 60 cm GURARI GCH E 610 X inox • Cuisinière mixte four électrique • 4 feux • Four 60 L • Adaptateur wok • Classe A");
		Product withHood = page(9_505_519_488_260L, "oven", "GURARI", "GCH E 610 X",
				"Cuisinière à gaz - GURARI - GCH E 610 X - Four électrique 60 L - Hotte aspirante 60 cm - 1000m³/h",
				"Cuisinière gaz pose libre 90 cm GCH E 610 X - Four électrique 60 L - Hotte aspirante 60 cm - 1000m³/h",
				"Cuisinière à gaz - - GCH E 610 X - Four électrique 60 L - Hotte aspirante 60 cm - 1000m³/h",
				"Cuisiniere Mixte 1 foyers INOX 60 L GCH E 610 X",
				"Cuisinière gaz pose libre 90 cm GURARI GCH E 610 X - Four électrique 60 L - Hotte aspirante 60 cm - 1000m³/h");
		group("oven|GURARI|GCHE610X", withHood, alone);

		judge(vertical("oven"), withHood, alone);

		assertDoubt(withHood, SameProductProof.BUNDLE);
		assertSeparate(alone, Confidence.CERTAIN);
	}

	@Test
	void gurariCookersWithTwoDifferentHoodsAreNotJoined() {
		Product inclined = page(759_973_056_087L, "oven", "GURARI", "GCH E 913 X",
				"Cuisinière à induction - - GCH E 913 X - 90 cm - 5 zones - Acier inoxydable",
				"Cuisinière à induction - GURARI - GCH E 913 X - 90 cm - 5 zones - Acier inoxydable",
				"Cuisiniere induction 5 zones dont 2 flex four multifonction 121L H.89 x L.90 x P.60 cm gch e 913 x -",
				"Cuisinière induction 90 cm GCH E 913 X inox + hotte inclinée noire GCH D 286 BL Prime . 5 zones . Four 121 L . Classe A");
		Product wall = page(759_973_056_032L, "oven", "GURARI", "GCH E 913 X",
				"Centre de cuisson à induction GCH E 913 90 cm Range Coocker 121L+GCH C 046 IS 9 Hotte aspirante",
				"Cuisinière à induction - GURARI - GCH E 913 X - 90 cm - 5 zones à induction - Four XXL 121L",
				"Cuisinière induction 90 cm GURARI GCH E 913 X inox + hotte murale 90 cm inox GCH C 046 IS 9 • 5 zones • Four 121 L • Classe A");
		group("oven|GURARI|GCHE913X", inclined, wall);

		judge(vertical("oven"), inclined, wall);

		assertDoubt(inclined, SameProductProof.BUNDLE);
		assertDoubt(wall, SameProductProof.BUNDLE);
	}

	@Test
	void kaiserOvenWithAHobIsNotTheOvenAlone() {
		Product withHob = page(9_502_265_378_722L, "oven", "KAISER", "EH 6427 AD",
				"Four électrique EH 6427 AD+KCT 97 FI La Perle encastrable rétro 73L 60 cm");
		Product alone = page(735_654_857_327L, "oven", "KAISER", "EH 6427 AD",
				"Four à encastrer - Kaiser - EH 6427 AD - 73L - Pyrolyse - Anthracite 60 cm",
				"Four à encastrer - - EH 6427 AD - 73L - Pyrolyse - Anthracite 60 cm",
				"Four encastrable rétro 60 cm EH 6427 AD, 73 L, pyrolyse, anthracite, classe A",
				"Kaiser Four encastrable rétro 60 cm EH 6427 AD 73 L pyrolyse anthracite classe A");
		group("oven|KAISER|EH6427AD", withHob, alone);

		judge(vertical("oven"), withHob, alone);

		assertLot(withHob, alone);
		assertSeparate(alone, Confidence.CERTAIN);
	}

	@Test
	void theVerdictsDependNeitherOnTheMasterNorOnTheOrder() {
		Product withHob = page(9_502_265_378_722L, "oven", "KAISER", "EH 6427 AD",
				"Four électrique EH 6427 AD+KCT 97 FI La Perle encastrable rétro 73L 60 cm");
		Product alone = page(735_654_857_327L, "oven", "KAISER", "EH 6427 AD",
				"Four à encastrer - Kaiser - EH 6427 AD - 73L - Pyrolyse - Anthracite 60 cm");
		group("oven|KAISER|EH6427AD", alone, withHob);

		judge(vertical("oven"), withHob, alone);

		assertLot(withHob, alone);
		assertSeparate(alone, Confidence.CERTAIN);
	}

	@Test
	void twoDifferentLotsAreNotJoined() {
		Product withHob = page(1L, "oven", "KAISER", "EH 6427 AD", "Four EH 6427 AD+KCT 97 FI La Perle 73L");
		Product withHood = page(2L, "oven", "KAISER", "EH 6427 AD", "Four EH 6427 AD + hotte aspirante 60 cm");
		group("oven|KAISER|EH6427AD", withHob, withHood);

		judge(vertical("oven"), withHob, withHood);

		assertSeparate(withHob, Confidence.CERTAIN);
		assertLot(withHood, withHob);
	}

	@Test
	void aLotIsNotReadInAVerticalWithoutBundleTerms() {
		Product split = page(1L, "air-conditioner", "MITSUBISHI", "MSZ-HR50VF", "Climatiseur MSZ-HR50VF + MUZ-HR50VF");
		Product other = page(2L, "air-conditioner", "MITSUBISHI", "MSZ-HR50VF", "Mitsubishi MSZ-HR50VF");
		group("air-conditioner|MITSUBISHI|MSZHR50VF", split, other);

		judge(vertical("air-conditioner"), split, other);

		assertJoined(split, other);
	}

	// Helpers

	private static void judge(VerticalConfig vertical, Product... pages) {
		SameProductGroups.assign(List.of(pages), vertical, SameProductCorrections.NONE, NOW, MAX_AGE);
	}

	/** A duplicate group of the beta, its first page being the master. */
	private static void group(String key, Product... pages) {
		for (Product page : pages) {
			ProductDuplicateGroup group = new ProductDuplicateGroup();
			group.setKey(key);
			group.setVertical(key.substring(0, key.indexOf('|')));
			group.setMasterId(pages[0].getId());
			page.setDuplicateGroup(group);
		}
	}

	private static Product page(long id, String vertical, String brand, String model, String... titles) {
		Product product = new Product(id);
		product.setVertical(vertical);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, model);
		AggregatedPrice offer = new AggregatedPrice();
		offer.setPrice(400.0);
		offer.setDatasourceName("shop");
		offer.setTimeStamp(NOW - Duration.ofHours(3).toMillis());
		product.getPrice().getOffers().add(offer);
		product.getPrice().setMinPrice(offer);
		product.setOffersCount(1);
		product.setOfferNames(new LinkedHashSet<>(List.of(titles)));
		return product;
	}

	private static VerticalConfig vertical(String id) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId(id);
		SameProductConfig sameProduct = new SameProductConfig();
		if ("oven".equals(id)) {
			sameProduct.setBundleTerms(OVEN_TERMS);
		}
		vertical.setSameProduct(sameProduct);
		return vertical;
	}

	/** The page stays alone and unproven: its own titles disagree. */
	private static void assertDoubt(Product page, String doubt) {
		assertSeparate(page, Confidence.UNPROVEN);
		assertThat(page.getModelGroup().getEvidence())
				.anySatisfy(evidence -> {
					assertThat(evidence.kind()).isEqualTo(EvidenceKind.TITLE);
					assertThat(evidence.name()).isEqualTo(doubt);
					assertThat(evidence.otherGtin()).isNull();
				});
	}

	/** The page sells another lot than a joined page: contradicted by it. */
	private static void assertLot(Product page, Product joined) {
		assertSeparate(page, Confidence.CONTRADICTED);
		assertThat(page.getModelGroup().getEvidence())
				.anySatisfy(evidence -> {
					assertThat(evidence.kind()).isEqualTo(EvidenceKind.TITLE);
					assertThat(evidence.name()).isEqualTo(SameProductProof.BUNDLE);
					assertThat(evidence.otherGtin()).isEqualTo(joined.gtin());
				});
	}

	/** Alone: CERTAIN when its titles prove it, without another page to join. */
	private static void assertSeparate(Product page, Confidence confidence) {
		assertThat(page.getModelGroup().getConfidence()).isEqualTo(confidence);
		assertThat(page.getModelGroup().getGtins()).containsExactly(page.gtin());
		assertThat(page.getModelGroup().getHeadId()).isEqualTo(page.getId());
		if (confidence != Confidence.CERTAIN) {
			assertThat(page.getModelGroup().getRelation()).isEqualTo(Relation.UNCERTAIN);
		}
	}

	private static void assertJoined(Product... pages) {
		String[] gtins = List.of(pages).stream().map(Product::gtin).toArray(String[]::new);
		assertThat(pages).allSatisfy(page -> {
			assertThat(page.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
			assertThat(page.getModelGroup().getConfidence()).isEqualTo(Confidence.CERTAIN);
			assertThat(page.getModelGroup().getGtins()).containsExactlyInAnyOrder(gtins);
		});
		assertThat(pages).filteredOn(page -> page.getModelGroup().isHead()).hasSize(1);
	}
}
