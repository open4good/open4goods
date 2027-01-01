package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;
import org.open4goods.model.product.SameProductCorrections.NameCorrection;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.product.VariantSummaries;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeMatrix;
import org.open4goods.model.vertical.matrix.AttributeScope;
import org.open4goods.model.vertical.matrix.MatrixAttribute;
import org.open4goods.model.vertical.matrix.VariantAxis;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import tools.jackson.databind.json.JsonMapper;

/**
 * Names, proof and lines of smartphones (ADR 0031, GOU-5759), read with the real {@code smartphones.yml} vocabulary and
 * {@code matrices/smartphones.yml} axes. The GTINs and stored values are the cases measured on beta on 2026-12-30
 * (ADR 0031, context); the titles follow the offers of those pages. GTINs from 8806095800001 are added pages.
 */
class SmartphoneVariantsTest {

	private static final long NOW = 1_767_052_800_000L;
	private static final Duration MAX_OFFER_AGE = Duration.ofDays(2);

	private static VerticalsConfigService service;

	private static VerticalConfig smartphones;

	@BeforeAll
	static void setUp() throws Exception {
		service = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		smartphones = service.getConfigById("smartphones");
	}

	@Test
	void theMatrixDeclaresTheAxesAndTheFlagsAreOff() {
		assertThat(VariantLines.isConcerned(smartphones)).isTrue();
		assertThat(VariantLines.isEnabled(smartphones, null)).isFalse();
		assertThat(VariantLines.isGoogleEnabled(smartphones, null)).isFalse();
		assertThat(VariantLines.isEnabled(smartphones, Set.of("smartphones"))).isTrue();
	}

	/** A vertical without a variant axis in its matrix has no line: smartphones only, for now. */
	@Test
	void onlyTheVerticalsWithAnAxisAreConcerned() {
		assertThat(service.getConfigsWithoutDefault(false).stream().filter(VariantLines::isConcerned)
				.map(VerticalConfig::getId)).containsExactly("smartphones");
	}

	/** A variant axis belongs to a VARIANT attribute, and a primary axis declares its order. */
	@Test
	void theMatrixRulesCheckTheAxis() {
		MatrixAttribute onModel = new MatrixAttribute();
		onModel.setKey("COLOR");
		onModel.setVariantAxis(VariantAxis.of(VariantAxis.Role.SECONDARY, null, null, true));
		MatrixAttribute withoutOrder = new MatrixAttribute();
		withoutOrder.setKey("STORAGE_CAPACITY");
		withoutOrder.setScope(AttributeScope.VARIANT);
		withoutOrder.setVariantAxis(VariantAxis.of(VariantAxis.Role.PRIMARY, null, null, null));
		AttributeMatrix matrix = new AttributeMatrix();
		matrix.setVertical("smartphones");
		matrix.setAttributes(List.of(onModel, withoutOrder));

		assertThat(AttributeMatrixRules.violations(matrix, "smartphones", Set.of("COLOR", "STORAGE_CAPACITY")))
				.contains("COLOR: variantAxis on an attribute of scope MODEL, VARIANT only",
						"STORAGE_CAPACITY: primary variantAxis without an order from 1");
	}

	/** Two shades of BLUE: one line, two products; a second "bleu nuit" page is the same product as the first. */
	@Test
	void twoShadesOfOneColourAreVariantsOfOneLine() {
		Product nightBlue = phone(8806095852393L, "SAMSUNG", 128, 12, "Samsung Galaxy S25 128 Go Bleu nuit",
				"Smartphone Samsung Galaxy S25 5G 128Go Bleu Nuit SM-S931B/DS");
		Product lightBlue = phone(8806095851143L, "SAMSUNG", 128, 12, "Samsung Galaxy S25 128 Go Bleu clair",
				"Samsung Galaxy S25 5G 12 Go RAM 128 Go Bleu Clair");
		Product nightBlueAgain = phone(8806095800001L, "SAMSUNG", 128, 12, "Galaxy S25 128 Go bleu nuit",
				"Samsung Galaxy S25 128Go Bleu Nuit");

		assign(nightBlue, lightBlue, nightBlueAgain);

		ProductModelGroup night = nightBlue.getModelGroup();
		assertThat(night.getConfidence()).isEqualTo(Confidence.CERTAIN);
		assertThat(night.getCandidateKey()).isEqualTo("smartphones|SAMSUNG|S25");
		assertThat(night.getName()).as("as a title writes it").isEqualTo("Galaxy S25");
		assertThat(night.getLineKey()).isEqualTo("smartphones|SAMSUNG|S25|128");
		assertThat(night.getShade()).isEqualTo("BLEU NUIT");
		assertThat(night.getRelation()).isEqualTo(Relation.SAME_PRODUCT);
		assertThat(night.getGtins()).containsExactly("8806095800001", "8806095852393");

		ProductModelGroup light = lightBlue.getModelGroup();
		assertThat(light.getRelation()).isEqualTo(Relation.VARIANT);
		assertThat(light.getShade()).isEqualTo("BLEU CLAIR");
		assertThat(light.getLineKey()).isEqualTo(night.getLineKey());
		assertThat(light.getGtins()).containsExactly("8806095851143");
		assertThat(light.getLineHeadId()).isEqualTo(night.getLineHeadId());
		assertThat(List.of(nightBlue, lightBlue, nightBlueAgain).stream()
				.filter(page -> page.getModelGroup().getLineHead()).count()).isEqualTo(1);
	}

	/** The page that only gives the clean code "SM-S931B" gets the name linked to that code. */
	@Test
	void aTitleWithTheCodeAloneCitesTheNameOfTheCode() {
		Product named = phone(8806095852393L, "SAMSUNG", 128, 12,
				"Smartphone Samsung Galaxy S25 5G 128Go Bleu Nuit SM-S931B/DS");
		Product code = phone(8806095800002L, "SAMSUNG", 256, 12, "SM-S931B 256 Go Noir");

		assign(named, code);

		assertThat(code.getModelGroup().getCandidateKey()).isEqualTo("smartphones|SAMSUNG|S25");
		assertThat(code.getModelGroup().getConfidence()).isEqualTo(Confidence.CERTAIN);
		assertThat(code.getModelGroup().getLineKey()).isEqualTo("smartphones|SAMSUNG|S25|256");
		assertThat(code.getModelGroup().getEvidence()).anyMatch(evidence -> evidence.kind() == EvidenceKind.TITLE
				&& "CODE".equals(evidence.name()));
	}

	/** Memory read as storage, card limit read as storage: contradicted, on a line of their own. */
	@Test
	void wrongStoredStoragesAreContradicted() {
		Product ultra = phone(8806095800003L, "SAMSUNG", 12, null,
				"Samsung Galaxy S25 Ultra 12 Go 256 Go Titane noir");
		Product mini64 = phone(6927391706042L, "OUKITEL", 1024, null, "Oukitel C17 Mini 64 Go",
				"OUKITEL C17 Mini Smartphone 1 To");
		Product mini32 = phone(6927391704826L, "OUKITEL", 2048, 12,
				"OUKITEL C17 Mini Smartphone 12Go + 32Go/jusquà 2To");

		assign(ultra, mini64, mini32);

		assertThat(ultra.getModelGroup().getCandidateKey()).isEqualTo("smartphones|SAMSUNG|S25ULTRA");
		assertThat(ultra.getModelGroup().getConfidence()).isEqualTo(Confidence.CONTRADICTED);
		assertThat(ultra.getModelGroup().getLineKey()).isEqualTo("8806095800003");
		assertThat(mini64.getModelGroup().getCandidateKey()).isEqualTo("smartphones|OUKITEL|C17MINI");
		assertThat(mini64.getModelGroup().getConfidence()).isEqualTo(Confidence.CONTRADICTED);
		assertThat(mini64.getModelGroup().getLineKey()).isEqualTo("6927391706042");
		assertThat(mini32.getModelGroup().getConfidence()).isEqualTo(Confidence.CONTRADICTED);
		assertThat(mini32.getModelGroup().getEvidence()).anyMatch(evidence -> evidence.kind() == EvidenceKind.MEASURE
				&& "STORAGE_CAPACITY".equals(evidence.name()) && "32".equals(evidence.value()));
		assertThat(List.of(ultra, mini64, mini32)).allMatch(page -> page.getModelGroup().getRelation() == Relation.UNCERTAIN);
	}

	/** A shorter name on the page is another model: unproven. */
	@Test
	void aShorterNameIsAnotherModel() {
		Product proMax = phone(195949770000L, "APPLE", 256, 8, "Apple iPhone 16 Pro Max 256 Go Titane naturel",
				"iPhone 16 Pro Max 256Go Titane Naturel", "iPhone 16 Pro 256 Go Titane naturel");

		assign(proMax);

		assertThat(proMax.getModelGroup().getCandidateKey()).isEqualTo("smartphones|APPLE|16PROMAX");
		assertThat(proMax.getModelGroup().getConfidence()).isEqualTo(Confidence.UNPROVEN);
		assertThat(proMax.getModelGroup().getLineKey()).isEqualTo(proMax.gtin());
		assertThat(proMax.getModelGroup().getEvidence()).anyMatch(evidence -> evidence.kind() == EvidenceKind.TITLE
				&& "OTHER_MODEL".equals(evidence.name()) && "16PRO".equals(evidence.otherValue()));
	}

	/** "5G" drops where the name has one network only, and stays where both exist. */
	@Test
	void theNetworkCountsOnlyWhereBothExist() {
		Product g35 = phone(840023200001L, "MOTOROLA", 128, 4, "Motorola moto g35 128 Go Vert");
		Product g355g = phone(840023200002L, "MOTOROLA", 128, 4, "moto g35 5G 128Go 4 Go RAM vert");
		Product note4g = phone(6941812700001L, "REDMI", 256, 8, "Xiaomi Redmi Note 14 4G 8 Go + 256 Go Noir");
		Product note5g = phone(6941812700002L, "REDMI", 256, 8, "Redmi Note 14 5G 8/256 Go Noir");
		Product noNetwork = phone(6941812700003L, "REDMI", 256, 8, "Redmi Note 14 256 Go Noir");

		assign(g35, g355g, note4g, note5g, noNetwork);

		assertThat(g35.getModelGroup().getCandidateKey()).isEqualTo("smartphones|MOTOROLA|G35");
		assertThat(g355g.getModelGroup().getCandidateKey()).isEqualTo("smartphones|MOTOROLA|G35");
		assertThat(g35.getModelGroup().getLineKey()).isEqualTo(g355g.getModelGroup().getLineKey());
		assertThat(note4g.getModelGroup().getCandidateKey()).isEqualTo("smartphones|REDMI|NOTE144G");
		assertThat(note5g.getModelGroup().getCandidateKey()).isEqualTo("smartphones|REDMI|NOTE145G");
		assertThat(note4g.getModelGroup().getConfidence()).isEqualTo(Confidence.CERTAIN);
		assertThat(note5g.getModelGroup().getConfidence()).isEqualTo(Confidence.CERTAIN);
		assertThat(noNetwork.getModelGroup()).isNull();
	}

	/** Two memories for one model and storage make two lines; the table separates a pair of one shade. */
	@Test
	void severalMemoriesMakeLinesAndTheTableSeparates() {
		Product eight = phone(6941812700011L, "REDMI", 256, 8, "Redmi Note 14 Pro 8 Go + 256 Go Noir");
		Product twelve = phone(6941812700012L, "REDMI", 256, 12, "Redmi Note 14 Pro 12+256 Go Noir");
		Product eightAgain = phone(6941812700013L, "REDMI", 256, 8, "Redmi Note 14 Pro 8Go/256Go Noir");
		SameProductCorrections separate = (id, otherId) -> Optional
				.of(new Correction(Decision.SEPARATE, "https://example.org/proof"))
				.filter(found -> Math.min(id, otherId) == 6941812700011L && Math.max(id, otherId) == 6941812700013L);

		VariantLines.assign(List.of(eight, twelve, eightAgain), smartphones, separate, NOW, MAX_OFFER_AGE);

		Map<Long, ProductModelGroup> links = List.of(eight, twelve, eightAgain).stream()
				.collect(Collectors.toMap(Product::getId, Product::getModelGroup));
		assertThat(links.get(6941812700011L).getLineKey()).isEqualTo("smartphones|REDMI|NOTE14PRO|256|8");
		assertThat(links.get(6941812700012L).getLineKey()).isEqualTo("smartphones|REDMI|NOTE14PRO|256|12");
		assertThat(links.get(6941812700012L).getRelation()).isEqualTo(Relation.UNCERTAIN);
		assertThat(links.get(6941812700011L).getRelation()).isEqualTo(Relation.VARIANT);
		assertThat(links.get(6941812700013L).getRelation()).isEqualTo(Relation.VARIANT);
	}

	/**
	 * GOU-5769: the table sets the name of one page before the proof, whatever its titles say, and every word of it
	 * counts; the name of every other page stays.
	 */
	@Test
	void theTableSetsTheNameOfOnePageOnly() {
		Product misread = phone(840023200001L, "MOTOROLA", 128, 4, "Motorola moto g35 128 Go Vert",
				"Motorola One 5 128 Go Vert");
		Product g35 = phone(840023200002L, "MOTOROLA", 128, 4, "moto g35 5G 128Go vert");
		Product turbo = phone(840023200003L, "MOTOROLA", 128, 4, "Motorola 128 Go Turbo G35");
		assign(misread, g35, turbo);
		assertThat(misread.getModelGroup().getConfidence()).isEqualTo(Confidence.UNPROVEN);
		String g35Before = JsonMapper.shared().writeValueAsString(g35.getModelGroup());
		String turboBefore = JsonMapper.shared().writeValueAsString(turbo.getModelGroup());

		VariantLines.Report report = VariantLines.assign(List.of(misread, g35, turbo), smartphones,
				names(Map.of(840023200001L, "Moto G35 Turbo")), NOW, MAX_OFFER_AGE);

		ProductModelGroup link = misread.getModelGroup();
		assertThat(link.getCandidateKey()).isEqualTo("smartphones|MOTOROLA|G35TURBO");
		assertThat(link.getName()).isEqualTo("Moto G35 Turbo");
		assertThat(link.getConfidence()).isEqualTo(Confidence.CERTAIN);
		assertThat(link.getLineKey()).isEqualTo("smartphones|MOTOROLA|G35TURBO|128");
		assertThat(link.getEvidence()).containsExactly(
				new Evidence(EvidenceKind.CORRECTION, "NAME", "https://example.org/proof", null, null));
		assertThat(report.corrected()).isEqualTo(1);
		assertThat(JsonMapper.shared().writeValueAsString(g35.getModelGroup())).isEqualTo(g35Before);
		assertThat(JsonMapper.shared().writeValueAsString(turbo.getModelGroup())).isEqualTo(turboBefore);

		// The name a title would give joins the line of that name; the capacities are still checked
		VariantLines.assign(List.of(misread, g35, turbo), smartphones,
				names(Map.of(840023200001L, "Motorola Moto G35")), NOW, MAX_OFFER_AGE);
		assertThat(misread.getModelGroup().getLineKey()).isEqualTo(g35.getModelGroup().getLineKey());
		misread.getAttributes().getIndexed().put("STORAGE_CAPACITY", new IndexedAttribute("STORAGE_CAPACITY", "256"));
		VariantLines.assign(List.of(misread, g35, turbo), smartphones,
				names(Map.of(840023200001L, "Motorola Moto G35")), NOW, MAX_OFFER_AGE);
		assertThat(misread.getModelGroup().getConfidence()).isEqualTo(Confidence.CONTRADICTED);
	}

	/** A page without any name gets one, and the network of the name separates it from the other network. */
	@Test
	void theNetworkOfASetNameCounts() {
		Product unnamed = phone(6941812700001L, "REDMI", 256, 8, "Smartphone 256 Go Noir");
		Product note5g = phone(6941812700002L, "REDMI", 256, 8, "Redmi Note 14 5G 8/256 Go Noir");
		assign(unnamed, note5g);
		assertThat(unnamed.getModelGroup()).isNull();

		VariantLines.assign(List.of(unnamed, note5g), smartphones,
				names(Map.of(6941812700001L, "Xiaomi Redmi Note 14 4G")), NOW, MAX_OFFER_AGE);
		assertThat(unnamed.getModelGroup().getCandidateKey()).isEqualTo("smartphones|REDMI|NOTE144G");
		assertThat(note5g.getModelGroup().getCandidateKey()).isEqualTo("smartphones|REDMI|NOTE14");

		VariantLines.assign(List.of(unnamed, note5g), smartphones,
				names(Map.of(6941812700001L, "Redmi Note 14 5G")), NOW, MAX_OFFER_AGE);
		assertThat(unnamed.getModelGroup().getLineKey()).isEqualTo(note5g.getModelGroup().getLineKey());
	}

	private static SameProductCorrections names(Map<Long, String> names) {
		return new SameProductCorrections() {
			@Override
			public Optional<Correction> find(long id, long otherId) {
				return Optional.empty();
			}

			@Override
			public Optional<NameCorrection> findName(String verticalId, long id) {
				return Optional.ofNullable(names.get(id)).filter(name -> "smartphones".equals(verticalId))
						.map(name -> new NameCorrection(name, "https://example.org/proof"));
			}
		};
	}

	/** The line head stays until a new winner wins two batches in a row. */
	@Test
	void theLineHeadIsStable() {
		Product first = phone(8806095852393L, "SAMSUNG", 128, 12, "Samsung Galaxy S25 128 Go Bleu nuit");
		Product second = phone(8806095851143L, "SAMSUNG", 128, 12, "Samsung Galaxy S25 128 Go Bleu clair");
		first.getPrice().getOffers().add(offer("shop"));
		second.getPrice().getOffers().add(offer("shop"));
		assign(first, second);
		long head = first.getModelGroup().getLineHeadId();
		Product other = head == first.getId() ? second : first;
		// The other page now has more offers: it wins, and becomes the head at the second batch only
		other.getPrice().getOffers().add(offer("other-shop"));
		assign(first, second);
		assertThat(first.getModelGroup().getLineHeadId()).isEqualTo(head);
		assertThat(first.getModelGroup().getLineChallengerId()).isEqualTo(other.getId());
		assign(first, second);
		assertThat(first.getModelGroup().getLineHeadId()).isEqualTo(other.getId());
	}

	/**
	 * GOU-5762: the most clicked page heads the line, before the offers of the master order; a page without clicks
	 * counts none, and the master order breaks a tie. The clicks are stored on every page.
	 */
	@Test
	void theMostClickedPageHeadsTheLine() {
		Product[] pages = s25Pages();
		Product offered = pages[0];
		Product clicked = pages[2];
		VariantLines.assign(List.of(pages), smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE,
				Map.of(pages[1].getId(), 10L, clicked.getId(), 50L));
		assertThat(List.of(pages)).allSatisfy(page -> assertThat(page.getModelGroup().getLineHeadId())
				.isEqualTo(clicked.getId()));
		assertThat(clicked.getModelGroup().getLineHead()).isTrue();
		assertThat(offered.getModelGroup().getClicks()).isZero();
		assertThat(clicked.getModelGroup().getClicks()).isEqualTo(50L);

		Product[] tied = s25Pages();
		VariantLines.assign(List.of(tied), smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE,
				Map.of(tied[0].getId(), 10L, tied[1].getId(), 10L));
		assertThat(tied[2].getModelGroup().getLineHeadId()).as("tie: the most offers").isEqualTo(tied[0].getId());

		Product[] unread = s25Pages();
		VariantLines.assign(List.of(unread), smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE, null);
		assertThat(unread[2].getModelGroup().getLineHeadId()).as("no key").isEqualTo(unread[0].getId());
		assertThat(unread[2].getModelGroup().getClicks()).isNull();
	}

	/** GOU-5762: a page that becomes the most clicked heads the line at the second batch it wins only. */
	@Test
	void aNewlyClickedPageHeadsTheLineAtItsSecondBatch() {
		Product[] pages = s25Pages();
		List<Product> line = List.of(pages);
		VariantLines.assign(line, smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE, Map.of());
		assertThat(pages[1].getModelGroup().getLineHeadId()).isEqualTo(pages[0].getId());

		Map<Long, Long> clicks = Map.of(pages[2].getId(), 30L);
		VariantLines.assign(line, smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE, clicks);
		assertThat(pages[1].getModelGroup().getLineHeadId()).isEqualTo(pages[0].getId());
		assertThat(pages[1].getModelGroup().getLineChallengerId()).isEqualTo(pages[2].getId());

		VariantLines.assign(line, smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE, clicks);
		assertThat(pages[1].getModelGroup().getLineHeadId()).isEqualTo(pages[2].getId());
		assertThat(pages[1].getModelGroup().getLineChallengerId()).isNull();
	}

	/** Three colours of the Galaxy S25 128 GB, one line; the first one has the most offers. */
	private static Product[] s25Pages() {
		Product night = phone(8806095852393L, "SAMSUNG", 128, 12, "Samsung Galaxy S25 128 Go Bleu nuit");
		Product light = phone(8806095851143L, "SAMSUNG", 128, 12, "Samsung Galaxy S25 128 Go Bleu clair");
		Product third = phone(8806095800018L, "SAMSUNG", 128, 12, "Samsung Galaxy S25 128 Go Menthe");
		night.getPrice().getOffers().add(offer("shop"));
		night.getPrice().getOffers().add(offer("other-shop"));
		light.getPrice().getOffers().add(offer("shop"));
		third.getPrice().getOffers().add(offer("shop"));
		return new Product[] { night, light, third };
	}

	/** GOU-5850: a suffix makes another model, written before or after the network word; "Air White" is a colour. */
	@Test
	void theSuffixesOfOppoAndHonorMakeOtherModels() {
		Product reno15 = phone(5410465312566L, "OPPO", 512, 8,
				"Smartphone 5G - OPPO Reno15 - 8 Go RAM - 512 Go - Aurore Blanche");
		Product reno15Fs = phone(6932169394949L, "OPPO", 512, 8,
				"Smartphone OPPO Reno15 FS 5G 8Go 512Go Bleu aurore", "OPPO Reno15 5G FS 512 Go");
		Product reno16 = phone(5410465313310L, "OPPO", 512, 8, "OPPO Reno16 5G 8 Go 512 Go Blanc");
		Product reno16Fs = phone(6942675412426L, "OPPO", 512, 8, "OPPO Reno16 FS 5G 8 Go 512 Go Blanc");
		Product honor = phone(6936520895229L, "HONOR", 256, 8, "Honor 600 5g 256gb 8gb Ram Black", "Honor 600");
		Product honorSmart = phone(6936520800001L, "HONOR", 256, 8, "Honor 600 Smart 5G 8 Go 256 Go Noir");
		Product airWhite = phone(6941763356970L, "REALME", 256, 8, "Realme 16 Air White 8 Go 256 Go");

		assign(reno15, reno15Fs, reno16, reno16Fs, honor, honorSmart, airWhite);

		assertThat(List.of(reno15, reno15Fs, reno16, reno16Fs, honor, honorSmart, airWhite))
				.extracting(page -> page.getModelGroup().getLineKey())
				.containsExactly("smartphones|OPPO|RENO15|512", "smartphones|OPPO|RENO15FS|512",
						"smartphones|OPPO|RENO16|512", "smartphones|OPPO|RENO16FS|512", "smartphones|HONOR|600|256",
						"smartphones|HONOR|600SMART|256", "smartphones|REALME|16|256");
		assertThat(airWhite.getModelGroup().getShade()).isEqualTo("AIR WHITE");
		VariantSummaries.assign(List.of(honor, honorSmart), smartphones, NOW, MAX_OFFER_AGE);
		assertThat(honor.getModelGroup().getVariants().pages()).extracting(VariantList.Variant::gtin)
				.containsExactly("6936520895229");
	}

	/** GOU-5850: an unknown word after the name, repeated in the titles, may be another model: not proven. */
	@Test
	void anUnknownWordInHalfOfTheTitlesIsNotProven() {
		Product known = phone(8806095800030L, "OPPO", 512, 8, "OPPO Reno15 5G 8 Go 512 Go Noir",
				"OPPO Reno15 Double SIM 512 Go");
		Product repeated = phone(8806095800031L, "OPPO", 512, 8, "OPPO Reno15 Zorg 5G 8 Go 512 Go Noir",
				"OPPO Reno15 5G Zorg 512 Go", "OPPO Reno15 512 Go");
		Product only = phone(8806095800032L, "OPPO", 512, 8, "OPPO Reno15 Zorg 512 Go Noir");
		Product half = phone(8806095800033L, "OPPO", 512, 8, "OPPO Reno15 Blip 512 Go", "OPPO Reno15 512 Go Noir");
		Product third = phone(8806095800034L, "OPPO", 512, 8, "OPPO Reno15 Zorg 512 Go", "OPPO Reno15 512 Go Noir",
				"OPPO Reno15 5G 512 Go");

		VariantLines.Report report = VariantLines.assign(List.of(known, repeated, only, half, third), smartphones,
				SameProductCorrections.NONE, NOW, MAX_OFFER_AGE);

		assertThat(List.of(known, repeated, only, half, third)).extracting(page -> page.getModelGroup().getConfidence())
				.containsExactly(Confidence.CERTAIN, Confidence.UNPROVEN, Confidence.UNPROVEN, Confidence.UNPROVEN,
						Confidence.CERTAIN);
		assertThat(report.unknownWordPages()).isEqualTo(3);
		assertThat(report.unknownWords().entrySet()).containsExactly(Map.entry("ZORG", 2), Map.entry("BLIP", 1));
		assertThat(repeated.getModelGroup().getLineKey()).isEqualTo("8806095800031");
		assertThat(repeated.getModelGroup().getEvidence()).anyMatch(
				evidence -> "UNKNOWN_WORD".equals(evidence.name()) && "ZORG".equals(evidence.otherValue()));
	}

	/** GOU-5850: "Orange" is a shade: the black and the orange Armor X13 are two products of one line. */
	@Test
	void blackAndOrangeAreNotTheSameProduct() {
		Product black = phone(6937748735472L, "ULEFONE", 64, 6, "Ulefone Armor X13 6 Go 64 Go Noir");
		Product orange = phone(6937748735533L, "ULEFONE", 64, 6, "Ulefone Armor X13 6 Go 64 Go Orange",
				"Ulefone Armor X13 6 Go 64 Go Noir");

		assign(black, orange);

		assertThat(orange.getModelGroup().getLineKey()).isEqualTo(black.getModelGroup().getLineKey());
		assertThat(List.of(black, orange)).allMatch(page -> page.getModelGroup().getRelation() == Relation.VARIANT);
	}

	/** GOU-5850: a stored colour that contradicts the shade read makes it unknown, grey and silver included. */
	@Test
	void aStoredColourThatContradictsTheShadePreventsTheJoin() {
		assertThat(relationWithStoredColours("Noir", "BLACK", "ORANGE")).isEqualTo(Relation.VARIANT);
		assertThat(relationWithStoredColours("Noir", "BLACK", "BLACK")).isEqualTo(Relation.SAME_PRODUCT);
		assertThat(relationWithStoredColours("Noir", "BLACK", null)).isEqualTo(Relation.SAME_PRODUCT);
		assertThat(relationWithStoredColours("Gris", "GREY", "SILVER")).isEqualTo(Relation.VARIANT);
	}

	/** GOU-5850: "+" and "Plus" are one name; a colour phrase after the name wins over a suffix. */
	@Test
	void plusHasOneKeyAndAColourWinsOverASuffix() {
		Product sign = phone(8806095858456L, "SAMSUNG", 512, 12, "Samsung Galaxy S25+ 12 Go 512 Go Vert d'eau",
				"Samsung Galaxy S25 Plus 5G 512 Go Vert d'eau");
		Product word = phone(8806095858457L, "SAMSUNG", 512, 12, "Samsung Galaxy S25 Plus 12 Go 512 Go Vert d'eau");
		Product white = phone(6941764486966L, "REALME", 256, 8, "Realme 16 Air White 8 Go 256 Go");

		assign(sign, word, white);

		assertThat(sign.getModelGroup().getCandidateKey()).isEqualTo("smartphones|SAMSUNG|S25PLUS");
		assertThat(sign.getModelGroup().getConfidence()).isEqualTo(Confidence.CERTAIN);
		assertThat(word.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
		assertThat(white.getModelGroup().getCandidateKey()).isEqualTo("smartphones|REALME|16");
	}

	/** GOU-5850: a phone sold with a watch stays in the line of the phone, but is not the same product. */
	@Test
	void aPackIsNeverTheSameProduct() {
		Product phone = phone(6939093008522L, "REDMI", 256, 4, "Xiaomi Redmi 17 5G 4 Go 256 Go Noir");
		Product pack = phone(739067029616L, "REDMI", 256, 4, "Xiaomi Redmi 17 5G 4 Go 256 Go Noir + Montre connectée",
				"Xiaomi Redmi 17 5G 4 Go 256 Go Noir");
		Product rare = phone(739067030377L, "REDMI", 256, 4, "Pack Xiaomi Redmi 17 5G 4 Go 256 Go Noir",
				"Xiaomi Redmi 17 5G 4 Go 256 Go Noir", "Redmi 17 5G 4 Go 256 Go Noir");

		assign(phone, pack, rare);

		assertThat(List.of(phone, pack, rare)).extracting(page -> page.getModelGroup().getLineKey())
				.containsOnly(phone.getModelGroup().getLineKey());
		assertThat(List.of(phone, pack, rare)).extracting(page -> page.getModelGroup().getRelation())
				.containsExactly(Relation.SAME_PRODUCT, Relation.VARIANT, Relation.SAME_PRODUCT);
	}

	/** GOU-5950: "Leitzphone" and "factice" name another product; "Leica" alone does not. */
	@Test
	void aWordOfAnotherProductInHalfOfTheTitlesIsNotProven() {
		Product ultra = phone(6932554483661L, "XIAOMI", 1024, 16, "Xiaomi 17 Ultra 1 To Vert",
				"Smartphone - XIAOMI - Xiaomi 17 Ultra - 16 Go RAM - 1 To - Vert - Téléobjectif Leica 200 MP 75–100 mm");
		Product leica = phone(8806095800040L, "XIAOMI", 1024, 16, "Xiaomi 17 Ultra Leica 5G 16 Go 1 To Noir");
		Product leitzphone = phone(6932554483708L, "XIAOMI", 1024, 16,
				"Xiaomi 17 Ultra Leica Leitzphone 5G - 16 Go RAM - 1 To - Noir",
				"17 Ultra Leica Leitzphone 5G 1TB/16GB Dual SIM Noir",
				"Leica Leitzphone Powered By Xiaomi 5g 16 Go/1 To Noir (black) Double Sim",
				"Xiaomi 17 Ultra Leica Leitzphone 5G 1TB/16GB Dual SIM Noir", "Xiaomi 17 ultra 1024 Go Noir",
				"17 ultra 1024 Go Noir", "Leica Leitzphone Powered By Xiaomi 5G 16 Go/1 To Noir (Black) Double SIM");
		Product rare = phone(8806095800041L, "XIAOMI", 1024, 16, "Xiaomi 17 Ultra Leitzphone 1 To Noir",
				"Xiaomi 17 Ultra 1 To Noir", "Xiaomi 17 Ultra 5G 1 To Noir");
		Product iphone = phone(8806095800042L, "APPLE", 128, 8, "Apple iPhone 16 128 Go Noir");
		Product blackDummy = phone(3615993792558L, "APPLE", 128, 8, "iPhone 16 128Go Noir (Factice BE)");
		Product blueDummy = phone(3615993792565L, "APPLE", 128, 8, "iPhone 16 128Go outremer (Factice BE)");

		assign(ultra, leica, leitzphone, rare, iphone, blackDummy, blueDummy);

		assertThat(List.of(ultra, leica, rare, iphone))
				.allMatch(page -> page.getModelGroup().getConfidence() == Confidence.CERTAIN);
		assertThat(List.of(leitzphone, blackDummy, blueDummy)).allSatisfy(page -> {
			assertThat(page.getModelGroup().getConfidence()).isEqualTo(Confidence.UNPROVEN);
			assertThat(page.getModelGroup().getLineKey()).isEqualTo(page.gtin());
			assertThat(page.getModelGroup().getEvidence())
					.anyMatch(evidence -> "OTHER_PRODUCT".equals(evidence.name()));
		});
		VariantSummaries.assign(List.of(ultra, leica, leitzphone, rare), smartphones, NOW, MAX_OFFER_AGE);
		assertThat(ultra.getModelGroup().getVariants().pages()).extracting(VariantList.Variant::gtin)
				.contains(leica.gtin()).doesNotContain(leitzphone.gtin());
	}

	/** GOU-5950: "+" and a word is a pack, whatever the accessory; the pages judged on beta, next to the bare phone. */
	@Test
	void aPlusAndAWordIsAPack() {
		assertThat(relationWithBarePhone(2026080500344L, "SAMSUNG", 128, 4, "Samsung Galaxy A17 5G 4 Go 128 Go Noir",
				"Samsung Galaxy A17 5G Noir (4 Go / 128 Go) + Zagg Crystal Defence Case")).isEqualTo(Relation.VARIANT);
		assertThat(relationWithBarePhone(6094052747789L, "SAMSUNG", 128, 6, "Samsung Galaxy A26 5G 6 Go 128 Go Noir",
				"Smartphone Samsung Galaxy A26 5G Smartphone 6/128 Go Noir (99936284) + FlexibleGlass"))
				.isEqualTo(Relation.VARIANT);
		assertThat(relationWithBarePhone(769663450019L, "XIAOMI", 256, 12, "Xiaomi 17T 12 Go 256 Go Bleu",
				"Smartphone - XIAOMI - 17T - 12 Go RAM - 256 Go ROM - Bleu + Original Xiaomi 67W Hypercharge"))
				.isEqualTo(Relation.VARIANT);
		assertThat(relationWithBarePhone(769663450101L, "XIAOMI", 256, 12, "Xiaomi 17T 12 Go 256 Go Bleu",
				"Smartphone - XIAOMI - 17T - 12 Go RAM - 256 Go ROM - Bleu + Original Xiaomi 120W Hypercharge"))
				.isEqualTo(Relation.VARIANT);
		assertThat(relationWithBarePhone(2525052611168L, "SAMSUNG", 256, 12, "Samsung Galaxy S26 12 Go 256 Go Noir",
				"Samsung Galaxy S26 + Prot SAFE",
				"Samsung Galaxy S26 + Prot SAFE 16 cm (6.3\") Double SIM Android 16.0 5G USB Type-C 12 Go 256 Go 4300 mAh Noir",
				"Galaxy S26 + Prot SAFE", "Smartphone Galaxy S26 5G Double SIM 256 Go 6.3'' Noir",
				"Samsung Smartphone Galaxy S26 256 Go Noir", "Smartphone Samsung Galaxy S26 256 Go 5G Noir"))
				.isEqualTo(Relation.VARIANT);
		assertThat(relationWithBarePhone(8806095800062L, "SAMSUNG", 256, 12, "Samsung Galaxy S26 12 Go 256 Go Noir",
				"Samsung Galaxy S26 12 Go 256 Go Noir,+GT5")).isEqualTo(Relation.VARIANT);
	}

	/** GOU-5950: a SIM, a memory, a memory card, a shade or a network after the "+" is the phone itself. */
	@Test
	void aPlusAndAWordOfThePhoneIsNotAPack() {
		String s25 = "Samsung Galaxy S25 5G Reconditionné | Simple Nano SIM + eSIM, 12 Go + 256 Go | 12/256GB ";
		String flip = "Samsung Galaxy Z Flip7 5G Reconditionné | Double SIM Nano + eSIM, 12 Go + 256 Go | 12/256GB ";
		Map<Long, String> s25Titles = Map.of(8581764319819L, s25 + "gris", 8581764319918L, s25 + "vert");
		Map<Long, String> flipTitles = Map.of(8581764327814L, flip + "bleu", 8581764327913L, flip + "noir",
				8581764328217L, flip + "rouge");
		s25Titles.forEach((gtin, title) -> assertThat(relationWithBarePhone(gtin, "SAMSUNG", 256, 12,
				"Samsung Galaxy S25 5G 12 Go 256 Go " + StringUtils.substringAfterLast(title, " "), title))
				.as(title).isEqualTo(Relation.SAME_PRODUCT));
		flipTitles.forEach((gtin, title) -> assertThat(relationWithBarePhone(gtin, "SAMSUNG", 256, 12,
				"Samsung Galaxy Z Flip7 5G 12 Go 256 Go " + StringUtils.substringAfterLast(title, " "), title))
				.as(title).isEqualTo(Relation.SAME_PRODUCT));
		assertThat(relationWithBarePhone(8581765147466L, "SAMSUNG", 128, 8, "Samsung Galaxy S24 FE 5G 8 Go 128 Go vert",
				"Samsung Galaxy S24 FE 5G Reconditionné | Double SIM Nano + eSIM, 8 Go + 128 Go | 128GB vert"))
				.isEqualTo(Relation.SAME_PRODUCT);
		for (String end : List.of("+ 5G", "+ RAM 12 Go", "+ microSD", "+ SD", "+ Noir", "(+ext)")) {
			assertThat(relationWithBarePhone(8806095800061L, "SAMSUNG", 256, 12, "Samsung Galaxy S25 12 Go 256 Go Noir",
					"Samsung Galaxy S25 12 Go 256 Go Noir " + end)).as(end).isEqualTo(Relation.SAME_PRODUCT);
		}
	}

	/** GOU-5950: the "+" glued to the network word is not the suffix of the name. */
	@Test
	void aPlusGluedToTheNetworkWordIsNotASuffix() {
		Product pack = phone(8806095800050L, "SAMSUNG", 128, 12, "Samsung Galaxy S25 5G+coque 128 Go Noir");
		Product plus = phone(8806095800051L, "SAMSUNG", 256, 12, "Samsung Galaxy S25+ 5G 256 Go Noir");

		assign(pack, plus);

		assertThat(pack.getModelGroup().getCandidateKey()).isEqualTo("smartphones|SAMSUNG|S25");
		assertThat(plus.getModelGroup().getCandidateKey()).isEqualTo("smartphones|SAMSUNG|S25PLUS");
	}

	/** GOU-5850: "16Go/512" is a memory then a storage; the number of a camera after a memory is not one. */
	@Test
	void aBareStorageAfterAMemoryIsRead() {
		Product right = phone(6942675417735L, "OPPO", 512, 16, "OPPO Find X10 Pro Max 16Go/512 Blanc");
		Product wrong = phone(6942675417742L, "OPPO", 16, null, "OPPO Find X10 Pro Max 16Go/512 Titane");
		Product camera = phone(6942675417743L, "OPPO", 512, 16, "OPPO Find X10 Pro Max 512 Go 16Go/64MP Noir");

		assign(right, wrong, camera);

		assertThat(List.of(right, wrong, camera)).extracting(page -> page.getModelGroup().getConfidence())
				.containsExactly(Confidence.CERTAIN, Confidence.CONTRADICTED, Confidence.CERTAIN);
	}

	/** GOU-5974: a capacity that is no storage step is a memory, or a memory with its virtual part; never a storage. */
	@Test
	void aCapacityThatIsNoStorageStepDoesNotContradictTheStorage() {
		Map<String, Integer> storages = new LinkedHashMap<>();
		storages.put("Oukitel WP62 5G 36Go + 512Go", 512);
		storages.put("Oukitel WP62 5G 24GO+256GO", 256);
		storages.put("Oukitel WP62 5G (12+36)Go+256Go", 256);
		storages.put("Oukitel WP62 5G 36(12+24)+512Go", 512);
		storages.put("Oukitel WP62 5G (16+32)Go + 512Go", 512);
		storages.put("Oukitel WP62 5G Android 1524GB+512GB", 512);
		storages.put("Oukitel WP62 5G 512Go ROM 6.6\" 48 Go RAM", 512);
		storages.put("Oukitel WP62 5G 32 Go RAM 512 Go", 512);

		storages.forEach((title, storage) -> {
			ProductModelGroup group = alone("OUKITEL", storage, title);
			assertThat(group.getConfidence()).as(title).isEqualTo(Confidence.CERTAIN);
			assertThat(group.getCandidateKey()).as(title).isEqualTo("smartphones|OUKITEL|WP62");
		});
	}

	/** GOU-5974: two storage steps stay a contradiction, also when the smaller one could be a memory. */
	@Test
	void twoStorageStepsStayAContradiction() {
		for (String title : List.of("Samsung Galaxy S25 256 Go 512 Go", "Samsung Galaxy S25 256 Go + 512 Go",
				"Samsung Galaxy S25 32 Go + 256 Go", "Samsung Galaxy S25 32 Go 256 Go", "Samsung Galaxy S25 2 To 256 Go")) {
			assertThat(alone("SAMSUNG", 256, title).getConfidence()).as(title).isNotEqualTo(Confidence.CERTAIN);
		}
		for (String title : List.of("Samsung Galaxy S25 512 Go", "Samsung Galaxy S25 16 Go", "Samsung Galaxy S25 32 Go",
				"Samsung Galaxy S25 2 To")) {
			assertThat(alone("SAMSUNG", 256, title).getConfidence()).as(title).isEqualTo(Confidence.CONTRADICTED);
		}
		assertThat(alone("SAMSUNG", 256, "Samsung Galaxy S25 16 Go", "Samsung Galaxy S25 256 Go").getConfidence())
				.isEqualTo(Confidence.CONTRADICTED);
		assertThat(alone("SAMSUNG", 256, "Samsung Galaxy S25 32 Go", "Samsung Galaxy S25 256 Go").getConfidence())
				.isEqualTo(Confidence.CONTRADICTED);
	}

	/** GOU-5974: "36 Go" is the "12 Go" phone with virtual memory: one line, but no proof that it is the same product. */
	@Test
	void anExtendedMemoryJoinsTheOnlyMemoryItCanComeFrom() {
		Product real = phone(6221300289252L, "OUKITEL", 512, 12, "Oukitel WP62 12 Go 512 Go Noir");
		Product total = phone(9344458581393L, "OUKITEL", 512, null, "Oukitel WP62 36Go + 512Go Noir");
		Product sum = phone(8806095800070L, "OUKITEL", 512, null, "Oukitel WP62 (12+24)Go + 512Go Noir");

		assign(real, total, sum);

		assertThat(List.of(real, total, sum)).extracting(page -> page.getModelGroup().getLineKey())
				.containsOnly("smartphones|OUKITEL|WP62|512");
		assertThat(total.getModelGroup().getRelation()).isNotEqualTo(Relation.SAME_PRODUCT);
		assertThat(sum.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
	}

	/** GOU-5974: without one memory they can both come from, 36 GB and 48 GB may be two phones. */
	@Test
	void twoExtendedMemoriesWithoutARealOneStayApart() {
		Product first = phone(6221300289252L, "OUKITEL", 512, null, "Oukitel WP62 36Go + 512Go Noir");
		Product second = phone(9344458581393L, "OUKITEL", 512, null, "Oukitel WP62 48Go + 512Go Noir");
		// 30 is no multiple of 12, and 36 is more than four times 8
		Product twelve = phone(8806095800071L, "OUKITEL", 256, 12, "Oukitel WP62 12 Go 256 Go Noir");
		Product thirty = phone(8806095800072L, "OUKITEL", 256, null, "Oukitel WP62 30Go + 256Go Noir");
		Product eight = phone(8806095800073L, "OUKITEL", 128, 8, "Oukitel WP62 8 Go 128 Go Noir");
		Product forty = phone(8806095800074L, "OUKITEL", 128, null, "Oukitel WP62 40Go + 128Go Noir");

		assign(first, second, twelve, thirty, eight, forty);

		assertThat(List.of(first, second, twelve, thirty, eight, forty))
				.extracting(page -> page.getModelGroup().getLineKey()).doesNotHaveDuplicates();
	}

	/** GOU-5974: a common word or a colour, before the name or glued to it, is not a part of the model. */
	@Test
	void aCommonWordOrAShadeGluedToTheNameIsNotAModel() {
		assertName("ONEPLUS", "NORD6", "OnePlus Smartphones Nord 6 256 Go");
		assertName("APPLE", "18PROMAX", "Apple Série 18 Pro Max 256 Go");
		assertName("ALCATEL", "FLAT3C", "Alcatel Pas Cher FLAT 3C 256 Go");
		assertName("SAMSUNG", "S25", "Samsung GALAXYS25VERT 256 Go");
		assertName("XIAOMI", "17ULTRA", "Xiaomi 17ULTRANOIR 256 Go");
		assertName("XIAOMI", "17ULTRA", "Xiaomi 17 Ultra Noir 256 Go");
	}

	/** GOU-5974: what is glued and is in no list stays a part of the model. */
	@Test
	void aModelSuffixGluedToTheNameStays() {
		assertName("SAMSUNG", "S25FE", "Samsung GALAXYS25FE 256 Go");
		assertName("SAMSUNG", "S25ULTRA", "Samsung GALAXYS25ULTRA 256 Go");
		assertName("XIAOMI", "17PRO", "Xiaomi 17PRO 256 Go");
		assertName("XIAOMI", "REDMINOTE15PRO", "Xiaomi REDMINOTE15PRO 256 Go");
	}

	private static void assertName(String brand, String key, String title) {
		assertThat(alone(brand, 256, title).getCandidateKey()).as(title).isEqualTo("smartphones|" + brand + "|" + key);
	}

	/** Model group of a page alone in its line. */
	private static ProductModelGroup alone(String brand, int storage, String... titles) {
		Product page = phone(8806095800075L, brand, storage, null, titles);
		assign(page);
		return page.getModelGroup();
	}

	/** Relation of a page next to a page of the bare phone with the same storage and memory. */
	private static Relation relationWithBarePhone(long id, String brand, int storage, int memory, String bareTitle,
			String... titles) {
		Product bare = phone(8806095800060L, brand, storage, memory, bareTitle);
		Product page = phone(id, brand, storage, memory, titles);
		assign(bare, page);
		assertThat(page.getModelGroup().getLineKey()).isEqualTo(bare.getModelGroup().getLineKey());
		return page.getModelGroup().getRelation();
	}

	/** Relation of the second of two pages with one title, whose stored colours are given. */
	private static Relation relationWithStoredColours(String shade, String first, String second) {
		Product one = phone(6937748735472L, "ULEFONE", 64, 6, "Ulefone Armor X13 6 Go 64 Go " + shade);
		Product two = phone(6937748735533L, "ULEFONE", 64, 6, "Ulefone Armor X13 6 Go 64 Go " + shade);
		one.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", first));
		if (second != null) {
			two.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", second));
		}
		assign(one, two);
		return two.getModelGroup().getRelation();
	}

	private static void assign(Product... pages) {
		VariantLines.assign(List.of(pages), smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE);
	}

	private static AggregatedPrice offer(String datasource) {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setPrice(799.0);
		offer.setDatasourceName(datasource);
		offer.setTimeStamp(NOW - Duration.ofHours(3).toMillis());
		return offer;
	}

	private static Product phone(long id, String brand, Integer storage, Integer memory, String... titles) {
		Product product = new Product(id);
		product.setVertical("smartphones");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
		if (storage != null) {
			product.getAttributes().getIndexed().put("STORAGE_CAPACITY",
					new IndexedAttribute("STORAGE_CAPACITY", String.valueOf(storage)));
		}
		if (memory != null) {
			product.getAttributes().getIndexed().put("RAM_CAPACITY",
					new IndexedAttribute("RAM_CAPACITY", String.valueOf(memory)));
		}
		product.setOfferNames(new LinkedHashSet<>(List.of(titles)));
		return product;
	}
}
