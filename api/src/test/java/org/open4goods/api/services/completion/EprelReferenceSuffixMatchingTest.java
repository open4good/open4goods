package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;

import ch.qos.logback.classic.Level;

/**
 * Cases of the EPREL lever 2 (GOU-3282): references matched once the colour, market or finish suffixes of the closed
 * list of their brand are removed, and the suffix listed first preferred among the records of one model.
 *
 * <p>Catalogue inputs come from the GOU-3271 annex {@code analyse-echantillons} and from GOU-3413 (02/12/2026).
 * EPREL records 2284559, 2526633, 2545342, 2496696, 2188815 and 2499377 are read from the public EPREL API on
 * 04/12/2026; the records marked synthetic give the siblings the analyses name without number. The search emulates
 * the tiers of {@link EprelSearchService#search(String, List, Collection)} on the lowercase keyword
 * {@code modelIdentifier}: exact term, regular expression with separators, prefix, best match and contains.
 *
 * <p>Product codes (GOU-3639): Whirlpool 2640635 and 2581621, AEG 41392, 44736, 225595, 44796, 304292, 298808 and
 * 508060 are read from {@code eprel-products} on 05/12/2026, catalogue inputs from {@code products-moustik}.
 *
 * <p>Other separators and suffixed records (GOU-3640): INDESIT 63905, Bomann 2764033 and 311997, Comfee 2269494 and
 * 2497335, Teka 944000 are read from {@code eprel-products} on 05/12/2026, catalogue inputs from the GOU-3271 annex
 * and {@code products-moustik}.
 */
class EprelReferenceSuffixMatchingTest {

	private static final List<EprelProduct> RECORDS = List.of(
			record("2284559", "Samsung", "SM-F966B/DS", "smartphonestablets20231669", 2286942L, 4465479L),
			record("2526633", "Samsung", "SM-A576B/DS", "smartphonestablets20231669", 2529088L, 5345117L),
			record("2545342", "TCL", "85T8DX1", "electronicdisplays", 2547803L, 5336538L),
			// Synthetic: the 85T8DXB, 85T8DXC and 85T8DX2 siblings of the annex, registered after the X1 record.
			record("900101", "TCL", "85T8DXB", "electronicdisplays", 900101L, 5400001L),
			record("900102", "TCL", "85T8DXC", "electronicdisplays", 900102L, 5400002L),
			record("900103", "TCL", "85T8DX2", "electronicdisplays", 900103L, 5400003L),
			record("2545364", "TCL", "65P79LX1", "electronicdisplays", 2547824L, 5325588L),
			record("2496696", "Bomann", "SBS 7367", "refrigeratingappliances2019", 2499117L, 5051801L),
			record("2188815", "Bomann", "KS 7254", "refrigeratingappliances2019", 2191034L, 4003009L),
			record("2499377", "SHARP", "QW-NI15I47D34X-FR", "dishwashers2019", 2501810L, 5056575L),
			// Synthetic: the Italian record of the same Sharp model, registered later.
			record("900201", "SHARP", "QW-NI15I47D34X-IT", "dishwashers2019", 900201L, 5500001L),
			// Synthetic numbers, models of GOU-3413 (wine coolers, refrigeratingappliances2019).
			record("900301", "Liebherr", "WPgbi 7473_994866651", "refrigeratingappliances2019", 900301L, 1L),
			record("900401", "Miele", "KWT 6722 iGS-1", "refrigeratingappliances2019", 900401L, 1L),
			// Synthetic: two article numbers of one Liebherr model, two model cores.
			record("900311", "Liebherr", "WPgbi 7474_994866661", "refrigeratingappliances2019", 900311L, 1L),
			record("900312", "Liebherr", "WPgbi 7474_994866662", "refrigeratingappliances2019", 900312L, 2L),
			// Synthetic: a model and its two longer siblings, as in the GOU-3278 titled-sibling cases.
			record("900601", "DOOGEE", "Blade10", "smartphonestablets20231669", 900601L, 1L),
			record("900602", "DOOGEE", "Blade10 Pro", "smartphonestablets20231669", 900602L, 2L),
			record("900603", "DOOGEE", "Blade10 Ultra", "smartphonestablets20231669", 900603L, 3L),
			record("2640635", "WHIRLPOOL", "TW 621 SILENCE FR 859991737740", "washingmachines2019", 2643080L, 5772556L),
			record("2581621", "WHIRLPOOL", "TW 621C SENSE WASH FR 859991737750", "washingmachines2019", 2584075L,
					5373108L),
			record("41392", "AEG", "L7TER652C 913123814", "washingmachines", 41456L, 3352188L),
			record("44736", "AEG", "L6TB62K 913123504", "washingmachines", 44800L, 3352269L),
			record("225595", "AEG", "L6TB62K 913123504", "washingmachines2019", 225758L, 3353694L),
			// Four PNC of one AEG model, three of them different: no product reference tells them apart.
			record("44796", "AEG", "L6TBD624G 913123629", "washingmachines", 44860L, 3352280L),
			record("304292", "AEG", "L6TBD624G 913123647", "washingmachines", 304475L, 3344942L),
			record("298808", "AEG", "L6TBD624G 913123647", "washingmachines2019", 298991L, 3345510L),
			record("508060", "AEG", "L6TBD624G 913143616", "washingmachines2019", 508550L, 5977563L),
			// Synthetic: a 9-digit block after the model of a brand without product codes.
			record("900701", "HISENSE", "WFQA8014EVJM 913123504", "washingmachines2019", 900701L, 1L),
			record("63905", "INDESIT", "BTW P D61253 (FR)", "washingmachines", 63969L, 3612267L),
			record("2764033", "Bomann", "KG 320.3", "refrigeratingappliances2019", 2766616L, 5708164L),
			record("311997", "Bomann", "KG 320.2", "refrigeratingappliances", 312180L, 5595221L),
			record("2269494", "COMFEE", "CFE12EW80/W-FR", "washingmachines2019", 2271869L, 4317797L),
			record("2497335", "Comfee", "CFE12EW80/W-UK", "washingmachines2019", 2499762L, 5052694L),
			record("944000", "TEKA", "RVU 10020 GBK ", "refrigeratingappliances2019", 945385L, 4181549L),
			// Synthetic: a 24.5-inch screen, and two colours of one model in parentheses.
			record("900801", "IIYAMA", "XG 24.5F", "electronicdisplays", 900801L, 1L),
			record("900811", "COMFEE", "CFE10EW80 (W)", "washingmachines2019", 900811L, 1L),
			record("900812", "COMFEE", "CFE10EW80 (B)", "washingmachines2019", 900812L, 2L));

	private static final List<String> WASHING_MACHINES = List.of("washingmachines2019", "washingmachines");
	private static final List<String> REFRIGERATORS = List.of("refrigeratingappliances2019", "refrigeratingappliances");

	@Test
	void samsungColourAndRegionSuffixGivesTheDualSimRecord() {
		Product product = complete(product("8806097423720", "SAMSUNG", "SM-F966BZSBEUE"), "smartphonestablets20231669",
				matching(p -> {
				}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2284559");
		assertThat(product.model()).isEqualTo("SM-F966BZSBEUE");
	}

	@Test
	void samsungRootIsSearchedWhenTheFirstSearchFindsNothing() {
		Product product = complete(product("8806099028206", "SAMSUNG", "SM-A576BLBBEUB"), "smartphonestablets20231669",
				matching(p -> {
				}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2526633");
	}

	@Test
	void tclModelTakesTheX1RecordAmongItsRegionalSuffixes() {
		Product product = complete(product("5901292531041", "TCL", "85T8D"), "electronicdisplays", matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2545342");
		assertThat(product.model()).isEqualTo("85T8D");
	}

	@Test
	void tclRegionalSuffixesAreRejectedWithoutMarketPreference() {
		Product product = complete(product("5901292531041", "TCL", "85T8D"), "electronicdisplays",
				matching(p -> p.setMarketSuffixPreference(false)));

		// Without the order of the list, X1, X2, XB and XC tie: four model identifiers, four model cores.
		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void bomannColourSuffixesAreRemoved() {
		Product sideBySide = complete(product("4004470180435", "BOMANN", "SBS7367-INOX"), "refrigeratingappliances2019",
				matching(p -> {
				}));
		Product fridge = complete(product("4004470772548", "BOMANN", "KS7254-BLANC"), "refrigeratingappliances2019",
				matching(p -> {
				}));

		assertThat(sideBySide.getExternalIds().getEprel()).isEqualTo("2496696");
		assertThat(sideBySide.model()).isEqualTo("SBS7367-INOX");
		assertThat(fridge.getExternalIds().getEprel()).isEqualTo("2188815");
	}

	@Test
	void liebherrIndexAndArticleNumberAreRemoved() {
		Product product = complete(product("4016803000000", "LIEBHERR", "WPGBI 7473-20"), "refrigeratingappliances2019",
				matching(p -> {
				}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("900301");
	}

	@Test
	void liebherrArticlesOfOneModelAreRejected() {
		Product product = complete(product("4016803000001", "LIEBHERR", "WPGBI 7474-20"), "refrigeratingappliances2019",
				matching(p -> {
				}));

		// _994866661 and _994866662 share the suffix rank but not the model core: they can differ in class.
		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void mieleFinishIsRemoved() {
		Product product = complete(product("4002516000000", "MIELE", "KWT 6722 IGS-1 OBSW"),
				"refrigeratingappliances2019", matching(p -> {
				}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("900401");
	}

	@Test
	void everyCaseStaysUnmatchedWithTheRuleOff() {
		// The title references (GOU-3283) read KWT 6722 iGS-1 in the long Miele model, the smartphone references
		// (GOU-4047) the Samsung code SM-F966B: off too.
		EprelMatchingProperties off = matching(p -> {
			p.setReferenceSuffixes(false);
			p.setTitleReferences(false);
			p.setSmartphoneReferences(false);
		});

		assertThat(Stream.of(
				complete(product("8806097423720", "SAMSUNG", "SM-F966BZSBEUE"), "smartphonestablets20231669", off),
				complete(product("5901292531041", "TCL", "85T8D"), "electronicdisplays", off),
				complete(product("4004470180435", "BOMANN", "SBS7367-INOX"), "refrigeratingappliances2019", off),
				complete(product("4016803000000", "LIEBHERR", "WPGBI 7473-20"), "refrigeratingappliances2019", off),
				complete(product("4002516000000", "MIELE", "KWT 6722 IGS-1 OBSW"), "refrigeratingappliances2019", off)))
				.allSatisfy(product -> assertThat(product.getExternalIds().getEprel()).as(product.model()).isNull());
	}

	@Test
	void suffixedRecordNeedsTheCatalogueBrand() {
		Product product = complete(product("6942351400000", "HISENSE", "85T8D"), "electronicdisplays", matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void suffixedRecordNamingAnotherGtinIsLeft() {
		EprelProduct otherGtin = record("900501", "TCL", "85T8DX1", "electronicdisplays", 900501L, 1L);
		otherGtin.setNumericGtin(5901292999999L);

		Product product = complete(product("5901292531041", "TCL", "85T8D"), "electronicdisplays", matching(p -> {
		}), List.of(otherGtin));

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void recordsOfSeveralModelsWithoutSuffixAreRejected() {
		Product product = product("5901292531041", "TCL", "85T8D");
		product.getAkaModels().add("65P79L");

		Product completed = complete(product, "electronicdisplays", matching(p -> {
		}), List.of(byNumber("2545342"), byNumber("2545364")));

		assertThat(completed.getExternalIds().getEprel()).isNull();
	}

	@Test
	void marketPreferenceReplacesTheItalianRecordOfTheUsualSelection() {
		// The usual selection takes the latest version, the Italian record; the preference then takes the French one.
		Product preferred = complete(product("4550556215350", "SHARP", "QWNI15I47D34X"), "dishwashers2019",
				matching(p -> {
				}), List.of(byNumber("900201"), byNumber("2499377")));
		Product versionOrder = complete(product("4550556215350", "SHARP", "QWNI15I47D34X"), "dishwashers2019",
				matching(p -> p.setMarketSuffixPreference(false)), List.of(byNumber("900201"), byNumber("2499377")));

		assertThat(preferred.getExternalIds().getEprel()).isEqualTo("2499377");
		assertThat(versionOrder.getExternalIds().getEprel()).isEqualTo("900201");
	}

	@Test
	void ambiguityRejectedByTheUsualSelectionIsNotReopened() {
		// BLADE10-NOIR finds Blade10 (best match tier); the titles name its two longer siblings, so the usual
		// selection rejects it. Blade10 equals the reference without its colour, yet the fallback must not take it.
		Product product = product("6923740200000", "DOOGEE", "BLADE10-NOIR");
		product.getOfferNames().add("Doogee Blade10 Pro Blade10 Ultra smartphone");
		EprelMatchingProperties matching = matching(p -> {
			List<EprelMatchingProperties.BrandReferenceSuffixes> table = new ArrayList<>(p.getBrandReferenceSuffixes());
			table.add(new EprelMatchingProperties.BrandReferenceSuffixes(List.of("Doogee"), List.of("-NOIR"),
					List.of()));
			p.setBrandReferenceSuffixes(table);
		});

		assertThat(complete(product, "smartphonestablets20231669", matching).getExternalIds().getEprel()).isNull();
	}

	@Test
	void whirlpool12ncIsFoundAfterTheModel() {
		Product silence = complete(product("3701693518625", "WHIRLPOOL", "TW621SILENCEFR"), WASHING_MACHINES,
				matching(p -> {
				}));
		Product senseWash = complete(product("8003437070280", "WHIRLPOOL", "TW621CSENSEWASHFR"), WASHING_MACHINES,
				matching(p -> {
				}));

		assertThat(silence.getExternalIds().getEprel()).isEqualTo("2640635");
		assertThat(silence.model()).isEqualTo("TW621SILENCEFR");
		assertThat(senseWash.getExternalIds().getEprel()).isEqualTo("2581621");
	}

	@Test
	void aegPncGivesTheRecordOfTheElectroluxCatalogueBrand() {
		// The prefix tier finds both registrations of L6TB62K 913123504; the 2019 label wins on its version.
		Product product = complete(product("7332543594900", "ELECTROLUX", "L6TB62K"), WASHING_MACHINES,
				matching(p -> {
				}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("225595");
		assertThat(product.model()).isEqualTo("L6TB62K");
	}

	@Test
	void aegPncIsFoundForTheModelWithoutCode() {
		Product product = complete(product("7332543606993", "ELECTROLUX", "L7TER652C"), WASHING_MACHINES,
				matching(p -> {
				}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("41392");
	}

	@Test
	void severalProductCodesOfOneModelAreRejected() {
		Product product = complete(product("7332543799961", "ELECTROLUX", "L6TBD624G"), WASHING_MACHINES,
				matching(p -> {
				}));

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void productCodeNeedsAnEquivalentBrandOrItsSwitch() {
		Product product = product("7332543594900", "ELECTROLUX", "L6TB62K");

		assertThat(complete(product, WASHING_MACHINES, matching(p -> p.setBrandEquivalenceOnEqualModel(false)))
				.getExternalIds().getEprel()).isNull();
		assertThat(complete(product("7332543594901", "CANDY", "L6TB62K"), WASHING_MACHINES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void everyProductCodeCaseStaysUnmatchedWithItsSwitchOff() {
		EprelMatchingProperties off = matching(p -> p.setProductCodeSuffixes(false));

		assertThat(Stream.of(
				complete(product("3701693518625", "WHIRLPOOL", "TW621SILENCEFR"), WASHING_MACHINES, off),
				complete(product("8003437070280", "WHIRLPOOL", "TW621CSENSEWASHFR"), WASHING_MACHINES, off),
				complete(product("7332543594900", "ELECTROLUX", "L6TB62K"), WASHING_MACHINES, off),
				complete(product("7332543606993", "ELECTROLUX", "L7TER652C"), WASHING_MACHINES, off)))
				.allSatisfy(product -> assertThat(product.getExternalIds().getEprel()).as(product.model()).isNull());
	}

	@Test
	void productCodeRuleAloneMatchesWithoutTheSuffixRule() {
		Product product = complete(product("3701693518625", "WHIRLPOOL", "TW621SILENCEFR"), WASHING_MACHINES,
				matching(p -> p.setReferenceSuffixes(false)));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2640635");
	}

	@Test
	void numericBlockOfAnotherBrandChangesNothing() {
		Product on = complete(product("6921727000000", "HISENSE", "WFQA8014EVJM"), WASHING_MACHINES, matching(p -> {
		}));
		Product off = complete(product("6921727000000", "HISENSE", "WFQA8014EVJM"), WASHING_MACHINES,
				matching(p -> p.setProductCodeSuffixes(false)));
		ReferenceSuffixTable table = new ReferenceSuffixTable(new EprelMatchingProperties().getBrandReferenceSuffixes());

		assertThat(on.getExternalIds().getEprel()).isEqualTo(off.getExternalIds().getEprel());
		assertThat(table.eprelModel("HISENSE", "WFQA8014EVJM 913123504")).isEmpty();
		// GOU-3281 references: purely numeric, or the EPREL model embedded after a prefix.
		assertThat(table.eprelModel("Cecotec", "A01_EU01_117901")).isEmpty();
		assertThat(table.eprelModel("WHIRLPOOL", "859991737740")).isEmpty();
		assertThat(table.catalogueReferences("WHIRLPOOL", List.of("859991737740", "01928"), true, true)).isEmpty();
		assertThat(table.catalogueReferences("AEG", List.of("A01_EU01_117901", "L6TB62K913123504"), true, true))
				.isEmpty();
		assertThat(table.eprelModel("AEG", "L6TB62K 813123504")).isEmpty();
		assertThat(table.catalogueReferences("ELECTROLUX", List.of("L7TER652C 913123814"), false, true))
				.containsExactly("L7TER652C");
	}

	@Test
	void suffixIsRemovedOnlyWhenAModelCodeRemains() {
		ReferenceSuffixTable table = new ReferenceSuffixTable(new EprelMatchingProperties().getBrandReferenceSuffixes());

		assertThat(table.eprelModel("TCL", "85T8DX1")).hasValueSatisfying(stripped -> {
			assertThat(stripped.reference()).isEqualTo("85T8D");
			assertThat(stripped.rank()).isZero();
		});
		assertThat(table.eprelModel("SHARP", "ES-NFA714BWNNA-IT")).hasValueSatisfying(
				stripped -> assertThat(stripped.rank()).isEqualTo(1));
		assertThat(table.eprelModel("TCL", "AX1")).isEmpty();
		assertThat(table.eprelModel("Hisense", "85T8DX1")).isEmpty();
		assertThat(table.catalogueReferences("SAMSUNG", List.of("SM-F966BZSBEUE", "SM F966BZSBEUE"), true, false))
				.containsExactly("SM-F966B");
		assertThat(table.catalogueReferences("SAMSUNG", List.of("SM-F966BZSBEUE", "SM-F966B"), true, false)).isEmpty();
		assertThat(table.catalogueReferences("SAMSUNG", List.of("SAMSUNG-SM-G556BZKDEEB-GALAXY"), true, false))
				.isEmpty();
	}

	@Test
	void parenthesesAndDotSeparateTheReference() {
		Product indesit = complete(product("8050147531990", "INDESIT", "BTWPD61253FR"), WASHING_MACHINES,
				matching(p -> {
				}));
		Product bomann = complete(product("4004470181067", "BOMANN", "KG320-3-INOX"), REFRIGERATORS, matching(p -> {
		}));

		assertThat(indesit.getExternalIds().getEprel()).isEqualTo("63905");
		assertThat(indesit.model()).isEqualTo("BTWPD61253FR");
		// KG320-3 without its colour; KG 320.2 is another revision.
		assertThat(bomann.getExternalIds().getEprel()).isEqualTo("2764033");
	}

	@Test
	void decimalPointIsNoSeparatorWithoutOneInTheReference() {
		Product product = complete(product("4948570100000", "IIYAMA", "XG245F"), "electronicdisplays", matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void suffixedRecordsNoTierFindsAreSearched() {
		Product sharp = complete(product("4550556215350", "SHARP", "QWNI15I47D34X"), "dishwashers2019", matching(p -> {
		}));
		Product comfee = complete(product("6975188289186", "COMFEE", "CFE12EW80W"), WASHING_MACHINES, matching(p -> {
		}));
		Product teka = product("8434778021097", "TEKA", "113610004");
		teka.getAkaModels().add("RVU10020");
		complete(teka, REFRIGERATORS, matching(p -> {
		}));

		assertThat(sharp.getExternalIds().getEprel()).isEqualTo("2499377");
		assertThat(sharp.model()).isEqualTo("QWNI15I47D34X");
		// The French record before the UK one.
		assertThat(comfee.getExternalIds().getEprel()).isEqualTo("2269494");
		assertThat(teka.getExternalIds().getEprel()).isEqualTo("944000");
	}

	@Test
	void colourInParenthesesIsNoEprelSuffix() {
		// The two colours follow the model as a separated block, but neither is a Comfee suffix.
		Product product = complete(product("6975188200000", "COMFEE", "CFE10EW80"), "washingmachines2019",
				matching(p -> {
				}), List.of());

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void everySeparatorOrSuffixedCaseStaysUnmatchedWithItsSwitchOff() {
		EprelMatchingProperties separatorsOff = matching(p -> p.setDotAndParenthesisSeparators(false));
		EprelMatchingProperties suffixedOff = matching(p -> p.setSuffixedRecordSearch(false));
		Product teka = product("8434778021097", "TEKA", "113610004");
		teka.getAkaModels().add("RVU10020");

		assertThat(Stream.of(
				complete(product("8050147531990", "INDESIT", "BTWPD61253FR"), WASHING_MACHINES, separatorsOff),
				complete(product("4004470181067", "BOMANN", "KG320-3-INOX"), REFRIGERATORS, separatorsOff),
				complete(product("4550556215350", "SHARP", "QWNI15I47D34X"), List.of("dishwashers2019"), suffixedOff),
				complete(product("6975188289186", "COMFEE", "CFE12EW80W"), WASHING_MACHINES, suffixedOff),
				complete(teka, REFRIGERATORS, suffixedOff)))
				.allSatisfy(product -> assertThat(product.getExternalIds().getEprel()).as(product.model()).isNull());
	}

	private static EprelProduct byNumber(String number) {
		return RECORDS.stream().filter(r -> r.getEprelRegistrationNumber().equals(number)).findFirst().orElseThrow();
	}

	private static EprelMatchingProperties matching(Consumer<EprelMatchingProperties> customizer) {
		EprelMatchingProperties matching = new EprelMatchingProperties();
		customizer.accept(matching);
		return matching;
	}

	private static Product product(String gtin, String brand, String model) {
		Product product = new Product(Long.valueOf(gtin));
		product.getAttributes().addReferentielAttribute(ReferentielKey.GTIN, gtin);
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
		product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		return product;
	}

	private static EprelProduct record(String number, String supplier, String model, String group, Long modelCoreId,
			Long versionId) {
		EprelProduct record = new EprelProduct();
		record.setEprelRegistrationNumber(number);
		record.setSupplierOrTrademark(supplier);
		record.setModelIdentifier(model);
		record.setProductGroup(group);
		record.setProductModelCoreId(modelCoreId);
		record.setVersionId(versionId);
		record.setLastVersion(false);
		return record;
	}

	private static Product complete(Product product, String eprelGroup, EprelMatchingProperties matching) {
		return complete(product, List.of(eprelGroup), matching, null);
	}

	private static Product complete(Product product, List<String> eprelGroups, EprelMatchingProperties matching) {
		return complete(product, eprelGroups, matching, null);
	}

	private static Product complete(Product product, String eprelGroup, EprelMatchingProperties matching,
			List<EprelProduct> firstSearch) {
		return complete(product, List.of(eprelGroup), matching, firstSearch);
	}

	/**
	 * @param firstSearch records the first search returns, {@code null} to emulate the production tiers
	 */
	private static Product complete(Product product, List<String> eprelGroups, EprelMatchingProperties matching,
			List<EprelProduct> firstSearch) {
		ApiProperties apiProperties = mock(ApiProperties.class);
		when(apiProperties.logsFolder()).thenReturn(System.getProperty("java.io.tmpdir"));
		when(apiProperties.aggLogLevel()).thenReturn(Level.WARN);
		when(apiProperties.getEprelMatching()).thenReturn(matching);
		AggregationFacadeService aggregationFacade = mock(AggregationFacadeService.class);
		when(aggregationFacade.getStandardAggregator()).thenReturn(mock(StandardAggregator.class));
		EprelCompletionService service = new EprelCompletionService(mock(VerticalsConfigService.class),
				mock(ProductRepository.class), apiProperties, new TieredEprelSearchService(firstSearch),
				aggregationFacade);
		VerticalConfig vertical = new VerticalConfig();
		vertical.setEprelGroupNames(eprelGroups);

		service.processProduct(vertical, product);
		return product;
	}

	/**
	 * EPREL search over {@link #RECORDS} with the tiers of the production search, on the sanitised candidates and the
	 * lowercase model identifiers (keyword with the {@code lowercase} normalizer, spaces kept).
	 */
	private static final class TieredEprelSearchService extends EprelSearchService {

		private static final EprelServiceProperties PROPERTIES = new EprelServiceProperties();
		private static final int MIN_PREFIX_LENGTH = 7;

		private List<EprelProduct> firstSearch;

		TieredEprelSearchService(List<EprelProduct> firstSearch) {
			super(null, PROPERTIES);
			this.firstSearch = firstSearch;
		}

		@Override
		public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
			if (firstSearch != null) {
				List<EprelProduct> answer = firstSearch;
				firstSearch = List.of();
				return answer;
			}
			List<String> candidates = ProductModelCandidateHelper.sanitise(models, PROPERTIES.getExcludeIfSpaces(),
					PROPERTIES.getMinAlnumLength());
			for (Tier tier : Tier.values()) {
				for (String model : candidates) {
					String value = model.trim().toLowerCase(Locale.ROOT);
					List<EprelProduct> results = inGroups(eprelCategories)
							.filter(r -> tier.matches(r.getModelIdentifier().toLowerCase(Locale.ROOT), value))
							.toList();
					if (!results.isEmpty()) {
						return results;
					}
				}
			}
			return new ArrayList<>();
		}

		@Override
		public List<EprelProduct> searchBySpaceInsensitiveModelWithCode(List<String> models,
				Collection<String> eprelCategories) {
			return ProductModelCandidateHelper.sanitise(models, PROPERTIES.getExcludeIfSpaces(),
					PROPERTIES.getMinAlnumLength()).stream()
					.map(model -> EprelSearchService.spaceInsensitiveRegex(model, true))
					.filter(Objects::nonNull)
					.map(regex -> inGroups(eprelCategories)
							.filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).matches(regex)).toList())
					.filter(results -> !results.isEmpty())
					.findFirst().orElse(List.of());
		}

		@Override
		public List<EprelProduct> searchByModelRegexp(String regex, Collection<String> eprelCategories) {
			return inGroups(eprelCategories).filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).matches(regex))
					.toList();
		}

		@Override
		public List<EprelProduct> searchByExactModel(String model, Collection<String> eprelCategories) {
			String value = model.trim().toLowerCase(Locale.ROOT);
			return inGroups(eprelCategories).filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).equals(value))
					.toList();
		}

		@Override
		public List<EprelProduct> searchByModelPrefix(String modelPrefix, Collection<String> eprelCategories) {
			String prefix = modelPrefix.trim().toLowerCase(Locale.ROOT);
			return inGroups(eprelCategories)
					.filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).startsWith(prefix))
					.toList();
		}

		@Override
		public List<EprelProduct> searchByProductModelCoreId(Long modelCoreId, Collection<String> eprelCategories) {
			return inGroups(eprelCategories).filter(r -> Objects.equals(r.getProductModelCoreId(), modelCoreId))
					.toList();
		}

		@Override
		public Optional<List<EprelProduct>> searchModelsBySupplier(Collection<String> suppliers,
				Collection<String> eprelCategories, int limit) {
			return Optional.of(inGroups(eprelCategories)
					.filter(r -> suppliers.stream().anyMatch(s -> s.equalsIgnoreCase(r.getSupplierOrTrademark())))
					.toList());
		}

		private static Stream<EprelProduct> inGroups(Collection<String> eprelCategories) {
			return RECORDS.stream().filter(r -> eprelCategories == null || eprelCategories.contains(r.getProductGroup()));
		}

		/** The model strategies of the production search, in order. */
		private enum Tier {
			EXACT {
				@Override
				boolean matches(String model, String value) {
					return model.equals(value);
				}
			},
			SPACE_INSENSITIVE {
				@Override
				boolean matches(String model, String value) {
					StringBuilder regex = new StringBuilder();
					value.chars().filter(Character::isLetterOrDigit).forEach(c -> regex
							.append(regex.isEmpty() ? "" : "[-_/ ]*").append((char) c));
					return value.length() >= 4 && !regex.isEmpty() && model.matches(regex.toString());
				}
			},
			PREFIX {
				@Override
				boolean matches(String model, String value) {
					return model.startsWith(value);
				}
			},
			BEST_MATCH {
				@Override
				boolean matches(String model, String value) {
					int lowerBound = Math.min(value.length(), MIN_PREFIX_LENGTH);
					for (int length = value.length(); length >= lowerBound; length--) {
						if (model.equals(value.substring(0, length))) {
							return true;
						}
					}
					return false;
				}
			},
			CONTAINS {
				@Override
				boolean matches(String model, String value) {
					return value.chars().filter(Character::isLetterOrDigit).count() >= 5 && model.contains(value);
				}
			};

			abstract boolean matches(String model, String value);
		}
	}
}
