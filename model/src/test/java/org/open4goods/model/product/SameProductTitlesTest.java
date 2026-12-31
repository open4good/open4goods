package org.open4goods.model.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;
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
			Lave-linge hublot ESSENTIEL B ELF1014-4b      | ELF10142N8009875   | false | true
			Lave linge hublot essentiel b ELF1014-2n 8009875 10 kg | ELF10142N8009875 | true | false
			Tcl 65P8K                                     | 65P89KX1           | false | true
			Tcl 65P89K - Aluminium brossé                 | 65P89KX1           | true  | false
			Lave linge hublot Haier HW90-B14IGITU1 9 kg   | HW90B14939S8       | false | true
			Lave-linge hublot Haier HW90-B14939S8-FR Noir | HW90B14939S8       | true  | false
			Lave-linge hublot Haier HW90-B14939-FR        | HW90B14939S8       | true  | false
			Smart-tech 50qv01v Tv 127 Cm 4k Ultra Hd      | 50UV01V            | false | true
			Smart Tech 50UV01V Noir                       | 50UV01V            | true  | false
			Samsung - Tv Qled Neoqled Tq65qn800d 8k Ai Smar | TQ65QN800DT      | true  | false
			Samsung 65QN800D - TV NeoQLED 65              | TQ65QN800DT        | false | false
			TV LED Tcl 55P631 139,7 cm Reconditionné      | 55P631X1           | true  | false
			Téléviseur Lg Qned Evo Ai 100qnedd87b 100 Pouces | 100QNED87B6     | false | false
			Réfrigérateur Multiportes Haier Hcr38s18enpt 467l | HCR3818ENPT     | false | false
			Téléviseur Lg 50qn70b Miniled 4k Noir 75 Cm   | 50QNED70B6C        | false | false
			Tv oled 48'' LG OLED48G6LS                    | OLED48G66LS        | false | false
			Lave-linge hublot HW90BP14357GTUFR 9 kg       | HW90BP14357GTU1    | false | false
			Tv Led 55'' Samsung Tq55lst7d2025             | TQ55LST7DAT        | false | false
			TV QLED Samsung The Frame QE55LS03 2019       | QE55LS03AAU        | true  | false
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
			Cuisinière à gaz EH 6427 AD+GCH S 482 60 IS - Four électrique 60 L         | true
			Cuisinière EH 6427 AD et GCH S 482 60 IS                                   | true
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
			Four EH 6427 AD + kit de nettoyage                                         | false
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
	 * beta ones, the last one the usual wording of a combined oven.
	 */
	@Test
	void aCombinedMicrowaveOvenIsNotALot() {
		Product first = page(7_332_543_997_411L, "oven", "ELECTROLUX", "KOFFP46H 949498277",
				"Four micro-ondes encastrable ELECTROLUX KOFFP46H");
		Product second = page(7_333_394_113_166L, "oven", "ELECTROLUX", "KOFFP46H 949498277",
				"Four micro-ondes encastrable ELECTROLUX KOFFP46H", "Four chaleur tournante ELECTROLUX KOFFP46H",
				"Four combiné micro-ondes encastrable ELECTROLUX KOFFP46H 43 L");
		group("oven|ELECTROLUX|KOFFP46H949498277", first, second);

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

	// The pairs of the beta batch of 30/12/2026 (GOU-5746)

	@Test
	void gurariCookerWithAHoodGluedByAPlusIsNotTheCookerAlone() {
		Product withHood = page(9_506_574_673_936L, "oven", "GURARI", "GCH E 610 BL",
				"Cuisinière à gaz - - GCH E 610 BL+GCH S 482 60 IS - Four électrique 60 L - Laqué noir - 60 cm",
				"Cuisinière à gaz - GURARI - GCH E 610 BL+GCH S 482 60 IS - Four électrique 60 L - Laqué noir - 60 cm",
				"Cuisinière gaz pose libre 60 cm GCH E 610 BL+GCH S 482 60 IS - Four électrique 60 L - Laqué noir - 60 cm",
				"Cuisinière gaz pose libre 60 cm GURARI GCH E 610 BL+GCH S 482 60 IS - Four électrique 60 L - Laqué noir - 60 cm");
		Product alone = page(9_509_931_229_685L, "oven", "GURARI", "GCH E 610 BL",
				"Cuisinière à gaz - Gurari - GCH E 610 BL - 60 cm - 4 Kw WOK - Four électrique 60 L",
				"Cuisiniere Mixte NATUREL 60 L", "Cuisinière à gaz - - GCH E 610 BL - 60 cm - 4 Kw WOK - Four électrique 60 L",
				"Cuisinière gaz pose libre 90 cm GCH E 610 BL - 4 Kw WOK - Four électrique 60 L",
				"Cuisinière gaz pose libre 90 cm GURARI GCH E 610 BL - 4 Kw WOK - Four électrique 60 L",
				"Cuisinière gaz 60 cm GCH E 610 BL noire . 4 feux dont WOK 4 kW . Four électrique 60 L multifonction . Classe A . Propane",
				"Cuisinière gaz 60 cm GURARI GCH E 610 BL noire • 4 feux dont WOK 4 kW • Four électrique 60 L multifonction • Classe A • Propane");
		group("oven|GURARI|GCHE610BL", withHood, alone);

		judge(vertical("oven"), withHood, alone);

		assertLot(withHood, alone);
		assertSeparate(alone, Confidence.CERTAIN);
	}

	@Test
	void tcl65p8kIsNotThe65p89k() {
		Product mixed = page(5_901_292_525_880L, "tv", "TCL", "65P89KX1",
				"TCL 65P89K - Classe de diagonale 65\" (64.5\" visualisable) - P89K Series TV LCD rétro-éclairée par LED - QLED - Smart TV - Google TV - 4K UHD (2160p) 3840 x 2160 - HDR - Quantum Dot - aluminium brossé",
				"TCL 65P8K 65\" (165 cm) Smart TV, QLED, Ultra HD - 4K",
				"TCL 65P8K - TV QLED 65 (165 cm) - 4K UHD 3840x2160 - 144 Hz - Dolby Vision - Google TV - 4xHDMI 2.1 - WiFi",
				"Tcl 65P8K", "TCL - P8K 65P8K tv 165,1 cm (65') 4K Ultra hd Smart tv Wifi Metallic 350 cd / m²",
				"TV TCL 4K QLED 65P8K 144Hz avec Google TV et système sonore Onkyo 2.1",
				"65P89K - Classe de diagonale 65\" (64.5\" visualisable) - P89K Series TV LCD rétro-éclairée par LED - QLED - Smart TV - Google TV - 4K UHD (2160p) 3840",
				"TV QLED 4K 65 (165 cm) 65P8K TCL", "65P8K",
				"TCL P8K 65P8K TV 165,1 cm (65\") 4K Ultra HD Smart TV Wifi Métallique 350 cd/m²", "TCL P8K 65P8K TV");
		Product p89k = page(5_901_292_527_341L, "tv", "TCL", "65P89KX1",
				"65p89k Tv Qled 65 (164 Cm) - 4k Uhd 3840x2160 - 144 Hz - Dolby Vision - Google Tv - 4xhdmi 2.1 - Wifi",
				"Tv led 65'' TCL 65P89K", "Tcl 65P89K - Aluminium brossé",
				"Tcl - Tv Qled 65p89k 164 Cm 4k Uhd 2025 Aluminium Brossé",
				"TCL 65T8B - TV QLED 65 (164 cm) - 4K UHD 3840x2160 - 144 Hz - Dolby Vision - Google TV - 4xHDMI 2.1 - WiFi",
				"TV LED Tcl QLED 65P89K 164 cm 2025",
				"TCL 65P89K - 65\" - P89K Series TV LCD rétro-éclairée par LED - QLED - Smart TV - Google TV - 4K UHD (2160p) 3840 x 2160 - HDR - Quantum Dot - aluminium...",
				"TCL - tv qled 65P89K 164 cm 4K uhd 2025 Aluminium brossé", "TV Tcl QLED 65P89K 164 cm 2025",
				"TCL - 65P89K",
				"TCL 65P89K TV QLED 65 (164 cm) - 4K UHD 3840x2160 - 144 Hz - Dolby Vision - Google TV - 4xHDMI 2.1 - WiFi",
				"QLED 65P89K 164 cm 2025", "TV QLED Tcl 65P89K 164 cm 4K UHD 2025 Aluminium brossé",
				"TCL P89K 65P89K TV 165,1 cm (65\") 4K Ultra HD Smart TV Wifi Métallique 350 cd/m²", "65P89K",
				"TCL P89K 65P89K TV", "Tv Qled 65'' Tcl 65p89k");
		group("tv|TCL|65P89KX1", mixed, p89k);

		judge(vertical("tv"), mixed, p89k);

		assertDoubt(mixed, SameProductProof.OTHER_MODEL);
		assertSeparate(p89k, Confidence.CERTAIN);
	}

	@Test
	void haierB14igituIsNotTheB14939() {
		Product mixed = page(6_921_081_595_855L, "washing-machine", "HAIER", "HW90-B14939S8", "Haier HW90-B14939S8 - Gris",
				"HW90-B14939S8",
				"Haier I-Pro Series 3 HW90-B14939S8 machine à laver Charge avant 9 kg 1400 tr/min Anthracite",
				"Haier I-Pro Series 3 HW90-B14939S8 washing machine",
				"Lave linge hublot Haier HW90-B14IGITU1 9 kg 1330 tr/min 59 cm",
				"Machine À Laver Haier Hw90b149398sib 60 Cm 1400 Rpm 9 Kg");
		Product head = page(6_921_081_595_848L, "washing-machine", "HAIER", "HW90-B14939S8",
				"Haier I-Pro Series 3 HW90-B14939S8 machine à laver chargement frontal 9 kg 1400 tr/min Anthracite",
				"Haier - Lave-linge Hublot 9kg 1400 Tours/min Hw90b14939s8fr",
				"Haier – Lave-linge Frontal 9kg A – Vitesse D'Essorage 1400 Trs/min – Niveau Sonore 67 Db – Fin Différée",
				"HW90-B14939S8", "Lave-linge frontal HAIER HW90B14939S8FR",
				"Lave-linge hublot HAIER I-Pro Series 3 HW90-B14939S8-FR - 9 kg - Direct Motion - L60cm - 1400trs/min Classe A - Noir",
				"Haier I-Pro Series 3 HW90B14939S8FR", "HAIER - HW90B14939S8FR");
		Product white = page(6_921_081_595_893L, "washing-machine", "HAIER", "HW90-B14939S8",
				"Haier - Lave linge hublot lave linge hublot",
				"Lave-linge I-Pro Series 3 - Haier HW90-B14939S8 - Classe A - Pose Libre - Chargement frontal - 9 kg - 1400 tours/min - Blanc",
				"Haier I-Pro Series 3 HW90-B14939S8 machine à laver Charge avant 9 kg 1400 tr/min Blanc", "HW90-B14939S8",
				"Lave-linge - HAIER - Pose Libre 9 Kg - HW90-B14939-FR -", "HW90-B14939-FR",
				"Lave-linge hublot Haier HW90-B14939-FR");
		Product refurbished = page(682_683_990_665L, "washing-machine", "HAIER", "HW90-B14939S8",
				"Lave-linge hublot HW90-B14939S8-FR Noir Reconditionné",
				"Lave-linge hublot Haier HW90-B14939S8-FR Noir Reconditionné");
		Product other = page(3_497_670_251_363L, "washing-machine", "HAIER", "HW90-B14939S8",
				"Haier - Lave Linge Hublot Hw90-B14939s8-Fr - 9 Kg - 1400 Tr/Min - Classe A - Moteur Direct Drive");
		group("washing-machine|HAIER|HW90B14939S8", head, mixed, white, refurbished, other);

		judge(vertical("washing-machine"), head, mixed, white, refurbished, other);

		assertDoubt(mixed, SameProductProof.OTHER_MODEL);
		assertJoined(head, white, refurbished, other);
	}

	@Test
	void essentielBElf10144bIsNotThe2n() {
		Product mixed = page(3_497_674_180_430L, "washing-machine", "ESSENTIEL B", "ELF1014-2N 8009875",
				"LAVCE LINGE 10KG 1400TR VAPEUR ESSENTIELB", "Essentiel b ELF1014-4b - Blanc",
				"Lave-linge hublot ESSENTIEL B ELF1014-4b",
				"Lave linge hublot essentiel b ELF1014-2n 8009875 10 kg 1400 tr/min 60 cm");
		Product elf2n = page(3_497_674_189_570L, "washing-machine", "ESSENTIEL B", "ELF1014-2N 8009875",
				"Lave linge hublot essentiel b ELF1014-2n 8009875 1400 tr/min 60 cm");
		group("washing-machine|ESSENTIELB|ELF10142N8009875", mixed, elf2n);

		judge(vertical("washing-machine"), mixed, elf2n);

		assertDoubt(mixed, SameProductProof.OTHER_MODEL);
		assertSeparate(elf2n, Confidence.CERTAIN);
	}

	@Test
	void smartTech50qv01vIsNotThe50uv01v() {
		Product mixed = page(5_999_862_972_103L, "tv", "SMART TECH", "50UV01V", "Smart Tech 50UV01V Noir", "50UV01V Noir",
				"Smart-tech 50qv01v Tv 127 Cm (50\") 4k Ultra Hd Smart Tv Wifi Gris 300 Cd/m²");
		Product uv01v = page(5_999_862_467_319L, "tv", "SMART TECH", "50UV01V",
				"Smart Tech TV LED 4K UHD 50UV01V - 50\" (126 cm) - Smart TV VIDAA - Molotov, Netflix, Prime Vidéo, Disney+, Youtube, Plex - 3xHDMI - 2xUSB - Mode Hotel");
		group("tv|SMARTTECH|50UV01V", uv01v, mixed);

		judge(vertical("tv"), uv01v, mixed);

		assertDoubt(mixed, SameProductProof.OTHER_MODEL);
		assertSeparate(uv01v, Confidence.CERTAIN);
	}

	/**
	 * The Frame of 2019 ({@code QE55LS03RAU}, EPREL 10975) is not the one of 2021 ({@code QE55LS03AAU}, EPREL 488079).
	 * Its title leaves out the last 3 characters, as many titles of real twins do: the rule joins them, the
	 * corrections table separates them.
	 */
	@Test
	void theFrameOf2019IsSeparatedByTheCorrectionsTable() {
		Product frame2019 = page(3_665_582_647_783L, "tv", "SAMSUNG", "QE55LS03AAU",
				"TV QLED Samsung The Frame QE55LS03 2019 • TV LED • Téléviseur");
		Product frame2021 = page(8_806_092_150_843L, "tv", "SAMSUNG", "QE55LS03AAU", "QE55LS03A The Frame QLED 4K UHD",
				"Samsung QE55LS03A The Frame", "TV The Frame 55\" QLED QE55LS03A Noir",
				"Samsung The Frame QE55LS03AAUXXC TV", "QE55LS03AAUXXC",
				"Samsung The Frame QE55LS03AAUXXC TV 139,7 cm (55\") 4K Ultra HD Smart TV Wifi Noir",
				"TV Samsung The Frame 55\" QLED QE55LS03A Noir");
		group("tv|SAMSUNG|QE55LS03AAU", frame2021, frame2019);

		judge(vertical("tv"), frame2021, frame2019);
		assertJoined(frame2021, frame2019);

		SameProductCorrections separate = (id, otherId) -> Math.min(id, otherId) == frame2019.getId()
				&& Math.max(id, otherId) == frame2021.getId()
						? Optional.of(new Correction(Decision.SEPARATE, "https://eprel.ec.europa.eu/screen/product/televisions/10975"))
						: Optional.empty();
		SameProductGroups.assign(List.of(frame2021, frame2019), vertical("tv"), separate, NOW, MAX_AGE);

		assertThat(frame2019.getModelGroup().getGtins()).containsExactly(frame2019.gtin());
		assertThat(frame2021.getModelGroup().getGtins()).containsExactly(frame2021.gtin());
	}

	// Short names of the same model, still joined (GOU-5746)

	@Test
	void samsungTq65qn800dIsTheTq65qn800dt() {
		Product short1 = page(3_497_670_246_529L, "tv", "SAMSUNG", "TQ65QN800DT",
				"Samsung - Tv Qled Neoqled Tq65qn800d 8k Ai Smar");
		Product full = page(8_806_095_478_432L, "tv", "SAMSUNG", "TQ65QN800DT",
				"Samsung 65QN800D - TV NeoQLED 65\" (165 cm) - 8K 7680x4320 - 100Hz - HDR - Smart TV - Gaming HUB - 4xHDMI - WiFi",
				"Samsung TV AI Neo QLED 65\" QN800D 2024, 8K, boîtier One Connect", "Samsung TQ65QN800DT",
				"TV AI Neo QLED 65\" QN800D 2024, 8K, boîtier One Connect");
		group("tv|SAMSUNG|TQ65QN800DT", short1, full);

		judge(vertical("tv"), short1, full);

		assertJoined(short1, full);
	}

	@Test
	void tcl55p631IsThe55p631x1() {
		Product refurbished = page(669_168_704_160L, "tv", "TCL", "55P631X1",
				"TV LED Tcl 55P631 139,7 cm Reconditionnï¿½", "55P631 139,7 cm Reconditionnï¿½",
				"TV LED TCL 55P631 139,7 cm Reconditionné", "TV LED Tcl 55P631 139,7 cm Reconditionné",
				"55P631 139,7 cm Reconditionné");
		Product p631 = page(5_901_292_518_622L, "tv", "TCL", "55P631X1",
				"Tcl P63 55p631 Tv 139,7 Cm (55\") 4k Ultra Hd Smart Tv Wifi Noir 240 Cd/m²", "55P631",
				"TCL P63 55P631 TV 139,7 cm (55\") 4K Ultra HD Smart TV Wifi Noir 240 cd/m²", "TCL P63 55P631 TV");
		group("tv|TCL|55P631X1", p631, refurbished);

		judge(vertical("tv"), p631, refurbished);

		assertJoined(p631, refurbished);
	}

	// The product number glued behind the model (GOU-5881)

	@ParameterizedTest(name = "{0} / {1} -> cites {2}, other model {3}")
	@CsvSource(delimiter = '|', textBlock = """
			Lave-vaisselle encastrable BEKO BDFN26440WC        | BDFN26440WC 7650303977 | true  | false
			Lave-vaisselle BDFN26440WC 7650303977 14 couverts  | BDFN26440WC 7650303977 | true  | false
			Lave-vaisselle BEKO BDFN26440XC                    | BDFN26440WC 7650303977 | false | true
			Lave-vaisselle BDFN26440WC 7650303999              | BDFN26440WC 7650303977 | false | true
			Lave-vaisselle BDFN26440WC 3497674178277           | BDFN26440WC 7650303977 | true  | false
			GORENJE GKP415-21                                  | GKP415-21_090246151    | true  | false
			Lave-linge ELVF44C 8 kg                            | 8012098 ELVF44C        | true  | false
			Congélateur Liebherr CNsfd 7723-20                 | CNsfd 7723 998765432   | true  | false
			Lave-linge hublot ESSENTIEL B ELF1014-4b           | ELF1014-2N 8009875     | false | true
			Lave linge ELF1014-2n 8009875 10 kg                | ELF1014-2N 8009875     | true  | false
			Lave linge 97537014 blanc                          | 97537014 12345678      | false | false
			Lave linge W7X blanc                               | W7X 12345678           | false | false
			""")
	void theTitlesCiteTheModelWithoutItsProductNumber(String title, String model, boolean cites, boolean otherModel) {
		SameProductProof.TitleReading reading = SameProductProof.readTitle(title, ProductDuplicateGroups.baseModel(model),
				DuplicateGroupOutsiders.citedModel(model), List.of());

		assertThat(reading.cites()).isEqualTo(cites);
		assertThat(reading.otherModel()).isEqualTo(otherModel);
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@CsvSource(delimiter = '|', textBlock = """
			BDFN26440WC 7650303977 | BDFN26440WC
			GKP415-21_090246151    | GKP41521
			8012098 ELVF44C        | ELVF44C
			ELF1014-2N 8009875     | ELF10142N8009875
			97537014 12345678      | 9753701412345678
			97537014               | 97537014
			W7X 12345678           | W7X12345678
			BTWHS 6261 FR/EF       | BTWHS6261FR
			85P8K                  | 85P8K
			""")
	void onlyAProductNumberWrittenApartLeavesTheModel(String model, String cited) {
		assertThat(DuplicateGroupOutsiders.citedModel(model)).isEqualTo(cited);
	}

	@Test
	void theHobAfterTheProductNumberMakesALot() {
		List<List<String>> terms = List.of(List.of("HOTTE"));

		assertThat(SameProductProof.readTitle("Four KOFFP46H 949498277 + KCT 97", "KOFFP46H949498277", "KOFFP46H", terms)
				.bundle()).isTrue();
		assertThat(SameProductProof.readTitle("Four KOFFP46H 949498277", "KOFFP46H949498277", "KOFFP46H", terms).bundle())
				.isFalse();
	}

	@Test
	void pagesOfOneProductNumberAreJoinedByTheShortModelAndTwoNumbersAreNot() {
		Product first = page(1L, "dishwasher", "BEKO", "BDFN26440WC 7650303977", "Lave-vaisselle BEKO BDFN26440WC");
		Product second = page(2L, "dishwasher", "BEKO", "BDFN26440WC 7650303977", "BEKO BDFN26440WC 14 couverts");
		Product third = page(3L, "dishwasher", "BEKO", "BDFN26440WC 7650303999", "Lave-vaisselle BEKO BDFN26440WC");
		Product fourth = page(4L, "dishwasher", "BEKO", "BDFN26440WC 7650303999", "BDFN26440WC");
		List<Product> pages = List.of(first, second, third, fourth);
		VerticalConfig vertical = vertical("dishwasher");
		assertThat(pages).extracting(page -> ProductDuplicateGroups.groupKey(page, vertical)).containsExactly(
				"dishwasher|BEKO|BDFN26440WC7650303977", "dishwasher|BEKO|BDFN26440WC7650303977",
				"dishwasher|BEKO|BDFN26440WC7650303999", "dishwasher|BEKO|BDFN26440WC7650303999");
		group("dishwasher|BEKO|BDFN26440WC7650303977", first, second);
		group("dishwasher|BEKO|BDFN26440WC7650303999", third, fourth);

		judge(vertical, first, second, third, fourth);

		assertJoined(first, second);
		assertJoined(third, fourth);
	}

	/** On the beta: {@code EW6S326A 914342347} and {@code EW6S326ABL 914342346} have two EPREL numbers. */
	@Test
	void electroluxEw6s326aIsNotTheEw6s326abl() {
		Product mixed = page(7_333_394_125_336L, "washing-machine", "ELECTROLUX", "EW6S326ABL 914342346",
				"Electrolux EW6S326ABL washing machine", "Lave linge hublot EW6S326A 914342347 6 kg 1151 tr/min 60 cm");
		Product white = page(7_333_394_125_343L, "washing-machine", "ELECTROLUX", "EW6S326ABL 914342346",
				"Electrolux EW6S326A washing machine", "Lave-linge Electrolux Ew6s326abl 6 Kg 1200 Tr/min Blanc");
		group("washing-machine|ELECTROLUX|EW6S326ABL914342346", mixed, white);

		judge(vertical("washing-machine"), mixed, white);

		assertDoubt(mixed, SameProductProof.OTHER_MODEL);
		assertSeparate(white, Confidence.CERTAIN);
	}

	// A shortened model next to the whole one (GOU-5887)

	/** The pairs that the beta joined wrongly after GOU-5881 (batch of 31/12/2026), with their real titles. */
	@ParameterizedTest(name = "{2} is not {4}")
	@CsvSource(delimiter = '|', textBlock = """
			washing-machine | BM34WFU48411A 7004840052 | Beko BM34WFU48411 - Blanc | 8690842670770 | Lave-linge Beko Bm34wfu48411a , Gris Anthracite, Capacité De 8 Kg | 8690842682193
			oven            | BBCM13300XC 7780382909   | BBCM13300X                | 8690842453267 | BBCM13300XC | 8690842522147
			refrigerator    | B5RCNE406HXBR 7282343715 | Réfrigérateur - combiné 3, B5RCNE406HXB Gris | 8690842497162 | Réfrigérateur congélateur bas Beko B5RCNE406HXBR | 8690842616174
			refrigerator    | B7RCNE407HXBR1 7282347602 | B7RCNE407HXBR            | 8690842580147 | Réfrigérateur congélateur en bas Beko Séries bPRO 700 B7RCNE407HXBR1 355 L Noir Carbone | 8690842674341
			""")
	void aShortenedModelIsNotTheWholeOneOfAnotherPage(String vertical, String model, String shortTitle, long shortId,
			String wholeTitle, long wholeId) {
		for (boolean shortFirst : List.of(true, false)) {
			Product shortened = page(shortId, vertical, "BEKO", model, shortTitle);
			Product whole = page(wholeId, vertical, "BEKO", model, wholeTitle);
			// The first page is the master, judged first when it may be proven
			Product[] pages = shortFirst ? new Product[] { shortened, whole } : new Product[] { whole, shortened };
			group(vertical + "|BEKO|" + ProductDuplicateGroups.baseModel(model), pages);

			judge(vertical(vertical), pages);

			assertSeparate(shortened, Confidence.UNPROVEN);
			assertSeparate(whole, Confidence.CERTAIN);
		}
	}

	@ParameterizedTest(name = "{0} / {1} -> {2}")
	@CsvSource(delimiter = '|', textBlock = """
			Lave-linge hublot Beko BM34WFU48411A      | BM34WFU48411A 7004840052 | true
			BM34WFU48411A7004840052                   | BM34WFU48411A 7004840052 | true
			Beko BM34WFU48411 Anthracite              | BM34WFU48411A 7004840052 | false
			Beko BM34WFU48411 Anthracite BM34WFU48411A | BM34WFU48411A 7004840052 | true
			Lave-linge EW6S326A blanc                 | EW6S326ABL 914342346     | false
			Electrolux LND5FE18S 177 cm               | LND5FE18S1 925503387     | false
			Refrigerateur ICSE1783-2098081751 bleu    | ICSE1783-2_098081751     | true
			Refrigerateur ICSE1783 2098081751 bleu    | ICSE1783-2_098081751     | true
			""")
	void theNextWordDoesNotCompleteAShortenedModel(String title, String model, boolean whole) {
		assertThat(SameProductProof.holdsWhole(title, ProductDuplicateGroups.baseModel(model),
				DuplicateGroupOutsiders.citedModel(model))).isEqualTo(whole);
	}

	/** Its titles hold another number, so the page that cites the whole model is not proven, but it is a witness. */
	@Test
	void theWholeModelOfAnUnprovenPageIsEnough() {
		Product doubtful = page(1L, "washing-machine", "ELECTROLUX", "EW6S326ABL 914342346", "Electrolux EW6S326ABL",
				"Lave linge hublot EW6S326A 914342347 6 kg");
		Product first = page(2L, "washing-machine", "ELECTROLUX", "EW6S326ABL 914342346", "Electrolux EW6S326A");
		Product second = page(3L, "washing-machine", "ELECTROLUX", "EW6S326ABL 914342346", "EW6S326A blanc");
		group("washing-machine|ELECTROLUX|EW6S326ABL914342346", doubtful, first, second);

		judge(vertical("washing-machine"), doubtful, first, second);

		assertDoubt(doubtful, SameProductProof.OTHER_MODEL);
		assertSeparate(first, Confidence.UNPROVEN);
		assertSeparate(second, Confidence.UNPROVEN);
	}

	/** The 72 L BBIE12100X no longer contradicts the 66 L BBIE12100XC. */
	@Test
	void theWholeModelIsJudgedBeforeTheShortenedOne() {
		Product shortened = page(8_690_842_522_932L, "oven", "BEKO", "BBIE12100XC 7727188412",
				"Four électrique - BEKO - Bbie12100X - 72 L - Classe A - Pyrolyse");
		Product whole = page(8_690_842_429_293L, "oven", "BEKO", "BBIE12100XC 7727188412",
				"Beko BBIE12100XC four 66 L 2400 W Acier inoxydable");
		group("oven|BEKO|BBIE12100XC7727188412", shortened, whole);

		judge(vertical("oven"), shortened, whole);

		assertSeparate(whole, Confidence.CERTAIN);
		assertSeparate(shortened, Confidence.CONTRADICTED);
	}

	@ParameterizedTest(name = "{1}: {2} = {3}")
	@CsvSource(delimiter = '|', textBlock = """
			dishwasher      | BDIN38560CF 7690303877 | Lave-vaisselle BEKO BDIN38560C | Lave-vaisselle BEKO BDIN38560C - 15 couverts - Reconditionné - Très bon état
			oven            | Y6POC67WH0 949284700   | Four encastrable ELECTROLUX FOE Y6POC67WH | Electrolux - Four Encastrable Foe Y6poc67wh
			washing-machine | VTD36026 -01           | Vedette - Lave Linge Top Vtd36026 | Lave-linge VEDETTE VTD36026-01 - 6 kg
			""")
	void aShortenedModelStillProvesWithoutTheWholeOneOrWithoutAProductNumber(String vertical, String model,
			String title, String otherTitle) {
		Product first = page(1L, vertical, "BEKO", model, title);
		Product second = page(2L, vertical, "BEKO", model, otherTitle);
		group(vertical + "|BEKO|" + ProductDuplicateGroups.baseModel(model), first, second);

		judge(vertical(vertical), first, second);

		assertJoined(first, second);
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
