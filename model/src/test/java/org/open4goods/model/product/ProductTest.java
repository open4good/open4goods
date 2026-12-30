package org.open4goods.model.product;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceType;
import org.open4goods.model.util.ProductModelCandidateHelper.ModelCandidateSource;

import tools.jackson.databind.json.JsonMapper;

class ProductTest
{

        @Test
        void removeDatasourceDataCleansEprelPayload()
        {
                Product product = new Product(1L);
                product.setEprelDatas(new EprelProduct());
                product.getExternalIds().setEprel("eprel-id");
                product.getDatasourceCodes().put("eprel", 123L);

                product.getDatasourceCategories().add("eprel-category");
                product.getDatasourceCategories().add("other-category");
                product.getCategoriesByDatasources().put("eprel", "eprel-category");
                product.getCategoriesByDatasources().put("other", "other-category");

                ProductAttribute eprelOnly = new ProductAttribute();
                eprelOnly.setName("eprel-only");
                eprelOnly.setValue("value");
                eprelOnly.getSource().add(source("eprel", "value"));
                product.getAttributes().getAll().put("eprel-only", eprelOnly);

                IndexedAttribute mixedSource = new IndexedAttribute();
                mixedSource.setName("mixed");
                mixedSource.setValue("eprel-value");
                mixedSource.getSource().add(source("eprel", "eprel-value"));
                mixedSource.getSource().add(source("other", "other-value"));
                product.getAttributes().getIndexed().put("mixed", mixedSource);

                product.removeDatasourceData("eprel");

                assertNull(product.getExternalIds().getEprel());
                assertNull(product.getEprelDatas());
                assertFalse(product.getDatasourceCodes().containsKey("eprel"));
                assertFalse(product.getCategoriesByDatasources().containsKey("eprel"));
                assertFalse(product.getDatasourceCategories().contains("eprel-category"));
                assertTrue(product.getDatasourceCategories().contains("other-category"));

                assertFalse(product.getAttributes().getAll().containsKey("eprel-only"));
                assertTrue(product.getAttributes().getIndexed().containsKey("mixed"));

                IndexedAttribute remainingAttribute = product.getAttributes().getIndexed().get("mixed");
                assertEquals("other-value", remainingAttribute.getValue());
                assertTrue(remainingAttribute.getSource().stream()
                                .allMatch(source -> "other".equalsIgnoreCase(source.getDataSourcename())));
        }

        @Test
        void removeDatasourceDataKeepsOtherDatasourcesAndReportsChanges()
        {
                Product product = new Product(2L);
                product.getDatasourceCodes().put("rakuten.com", 1L);
                product.getDatasourceCodes().put("Rakuten FR", 2L);
                product.getCategoriesByDatasources().put("rakuten.com", "LIVRES");
                product.getCategoriesByDatasources().put("fnac.com", "LIVRES");
                product.getDatasourceCategories().add("LIVRES");
                product.getDescriptionsByDatasource().put("rakuten.com", "desc");
                product.getDescriptionsByDatasource().put("fnac.com", "other desc");
                product.getAkaBrands().put("rakuten.com", "FOLIO");

                assertTrue(product.removeDatasourceData("rakuten.com"));

                assertEquals(Set.of("Rakuten FR"), product.getDatasourceCodes().keySet());
                assertEquals(Set.of("fnac.com"), product.getCategoriesByDatasources().keySet());
                // Still mapped by fnac.com
                assertTrue(product.getDatasourceCategories().contains("LIVRES"));
                assertEquals(Set.of("fnac.com"), product.getDescriptionsByDatasource().keySet());
                assertTrue(product.getAkaBrands().isEmpty());

                assertFalse(product.removeDatasourceData("rakuten.com"));
                assertFalse(product.removeDatasourceData(" "));
        }

        @Test
        void removeDatasourceDataRemovesTheRecordAttribution()
        {
                Product product = new Product(3L);
                product.getSourceAttributions().put("fr-indice-durabilite", attribution("3600000000001"));
                product.getSourceAttributions().put("fr-indice-reparabilite", attribution("3600000000001"));

                assertTrue(product.removeDatasourceData("fr-indice-durabilite"));

                assertEquals(Set.of("fr-indice-reparabilite"), product.getSourceAttributions().keySet());
                assertFalse(product.removeDatasourceData("fr-indice-durabilite"));
        }

        /** GOU-5536: the images of a brand leave with it, the cover too when it was one of them, and no other image does. */
        @Test
        void removeDatasourceDataRemovesTheImagesOfABrandOnly() throws Exception
        {
                Product product = new Product(4L);
                Resource kept = image("kept", 0, 100);
                kept.setDatasourceName("manufacturer");
                Resource cover = image("cover", 0, 100);
                cover.setDatasourceName("manufacturer");
                Resource merchant = image("merchant", 1, 100);
                merchant.setDatasourceName("fnac.com");
                Resource unnamed = image("unnamed", 2, 100);
                Resource waiting = new Resource("https://example.test/waiting.jpg");
                waiting.setDatasourceName("manufacturer");
                product.setResources(new java.util.HashSet<>(Set.of(kept, cover, merchant, unnamed, waiting)));
                product.setCoverImagePath(cover.path());
                // A brand image is shown from our copy only, never by the address of the brand
                assertTrue(product.unprocessedimages().stream().noneMatch(r -> "manufacturer".equals(r.getDatasourceName())));

                assertFalse(product.removeDatasourceData("eprel"));
                // Any other source keeps its images, also those another merchant sells with
                assertFalse(product.removeDatasourceData("fnac.com"));
                assertEquals(Set.of(kept, cover, merchant, unnamed, waiting), product.getResources());
                assertEquals(cover.path(), product.getCoverImagePath());
                assertTrue(product.removeDatasourceData("manufacturer", List.of(kept.getUrl(), cover.getUrl())));
                assertEquals(Set.of(kept, cover, merchant, unnamed), product.getResources());
                assertEquals(cover.path(), product.getCoverImagePath());

                assertTrue(product.removeDatasourceData("manufacturer", List.of(kept.getUrl())));
                assertNull(product.getCoverImagePath());
                product.setCoverImagePath(merchant.path());
                assertTrue(product.removeDatasourceData("manufacturer"));
                assertEquals(Set.of(merchant, unnamed), product.getResources());
                assertEquals(Set.of(merchant, unnamed), Set.copyOf(product.images()));
                assertEquals(merchant.path(), product.getCoverImagePath());
        }

        @Test
        void sourceAttributionsSurviveAJsonRoundTrip()
        {
                Product product = new Product(4L);
                product.getSourceAttributions().put("fr-indice-durabilite", attribution("3600000000001"));
                product.getSourceAttributions().put("fr-indice-reparabilite",
                                new SourceAttribution("42", null, null, 1_764_547_200_000L, "h2"));
                JsonMapper mapper = JsonMapper.builder().build();

                Product read = mapper.readValue(mapper.writeValueAsString(product), Product.class);

                assertEquals(product.getSourceAttributions(), read.getSourceAttributions());
        }

        private static SourceAttribution attribution(String recordId)
        {
                return new SourceAttribution(recordId, "https://www.data.gouv.fr/fr/datasets/indice/#" + recordId,
                                1_764_460_800_000L, 1_764_547_200_000L, "h1");
        }

        private SourcedAttribute source(String datasource, String value)
        {
                SourcedAttribute sourcedAttribute = new SourcedAttribute();
                sourcedAttribute.setDataSourcename(datasource);
                sourcedAttribute.setValue(value);
                return sourcedAttribute;
        }

	@Test
	void testAddBrandAliasCaseSensitivity() {
		Product product = new Product(1L);
		java.util.Map<String, String> aliases = new java.util.HashMap<>();
		aliases.put("LG Electronics Inc.", "LG"); // Mixed case key
		aliases.put("LG ELECTRONICS", "LG"); // Uppercase key

		org.open4goods.model.vertical.VerticalConfig vc = new org.open4goods.model.vertical.VerticalConfig();
		vc.setBrandsAlias(aliases);
		// We use the map FROM the config object to ensure the cleaning logic was applied
		java.util.Map<String, String> cleanedAliases = vc.getBrandsAlias();

		// Test case 1: Exact match with uppercase key (Should work if logic matches
		// normalized input)
		product.addBrand("test", "LG ELECTRONICS", null, cleanedAliases);
		assertEquals("LG", product.brand(), "LG ELECTRONICS should be aliased to LG");

		// reset
		product = new Product(2L);

		// Test case 2: Mixed case input, matching uppercase key (Should work because
		// input is uppercased)
		product.addBrand("test", "LG Electronics", null, cleanedAliases);
		assertEquals("LG", product.brand(), "LG Electronics should be aliased to LG (via uppercase key)");

		// reset
		product = new Product(3L);

		// Test case 3: Mixed case input, matching mixed case key
		// "LG Electronics Inc." -> "LG ELECTRONICS INC." (input uppercased)
		// Map should now have "LG ELECTRONICS INC." because we ran it through
		// setBrandsAlias which uppercases keys.
		product.addBrand("test", "LG Electronics Inc.", null, cleanedAliases);

		assertEquals("LG", product.brand(), "LG Electronics Inc. should be aliased to LG");
	}

        @Test
        void addModelIgnoresNoisyMerchantTitles()
        {
                Product product = new Product(1L);

                product.addModel("SMARTPHONE GT7 PRO 6,78 5G DOUBLE NANO SIM 512 GO GRIS");

                assertNull(product.model());
                assertTrue(product.getAkaModels().isEmpty());
        }

        @Test
        void promoteModelSetsCanonicalAndPrunesNoisyAlternateModels()
        {
                Product product = new Product(1L);
                product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "NV7B4550VAS/U1");
                product.setAkaModels(Set.of("SM-S921B/DS", "12GO/512GO",
                                "SMARTPHONE GT7 PRO 6,78 5G DOUBLE NANO SIM 512 GO GRIS"));

                boolean promoted = product.promoteModel(" sm-s921b/ds ");

                assertTrue(promoted);
                assertEquals("SM-S921B/DS", product.model());
                assertTrue(product.getAkaModels().contains("NV7B4550VAS/U1"));
                assertFalse(product.getAkaModels().contains("SM-S921B/DS"));
                assertFalse(product.getAkaModels().contains("12GO/512GO"));
        }

        @Test
        void forceModelUsesPromotionCleanup()
        {
                Product product = new Product(1L);
                product.forceModel("56X55X59");

                assertNull(product.model());
                assertTrue(product.getAkaModels().isEmpty());

                product.forceModel("fs1600h");

                assertEquals("FS1600H", product.model());
                assertTrue(product.getAkaModels().isEmpty());
        }

        @Test
        void addModelReplacesInvalidExistingCanonicalModel()
        {
                Product product = new Product(1L);
                product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL,
                                "SMARTPHONE GT7 PRO 6,78 5G DOUBLE NANO SIM 512 GO GRIS");

                product.addModel("FS1600H");

                assertEquals("FS1600H", product.model());
                assertTrue(product.getAkaModels().isEmpty());
        }

        @Test
        void strongSourcePromotionAcceptsNamedModelWithReadableCasing()
        {
                Product product = new Product(1L);

                boolean promoted = product.promoteModel("My Time", ModelCandidateSource.OFFICIAL_TEXT);

                assertTrue(promoted);
                assertEquals("My Time", product.model());
        }

        @Test
        void weakSiblingDriftDoesNotReplaceCanonicalModel()
        {
                Product product = new Product(1L);
                product.addModel("4D 511");

                product.addModel("4D 515", ModelCandidateSource.TITLE_INFERRED);

                assertEquals("4D 511", product.model());
                assertTrue(product.getAkaModels().isEmpty());
        }

        @Test
        void canonicalElectionDoesNotUseShortestWeakCandidate()
        {
                Product product = new Product(1L);

                product.addModel("NV7B4550VAS/U1");
                product.addModel("NV7B4550");

                assertEquals("NV7B4550VAS/U1", product.model());
                assertTrue(product.getAkaModels().contains("NV7B4550"));
        }

    @org.junit.jupiter.api.Test
    void sourcesExcludeTechnicalDatasourceCodes() {
        Product product = new Product(1L);
        product.getDatasourceCodes().put("rakuten.com", 1L);
        product.getDatasourceCodes().put("eprel", 2L);
        product.getDatasourceCodes().put(Product.EPREL_SEARCH_SIGNATURE_CODE, -3L);
        product.getDatasourceCodes().put(Product.WIKIDATA_MISS_CODE, 4L);
        product.getDatasourceCodes().put(Product.ICECAT_MISS_CODE, 5L);

        product.refreshSources();

        org.assertj.core.api.Assertions.assertThat(product.getSources()).containsExactly("eprel", "rakuten.com");
        product.removeDatasourceData("eprel");
        product.refreshSources();
        org.assertj.core.api.Assertions.assertThat(product.getSources()).containsExactly("rakuten.com");
    }

    @org.junit.jupiter.api.Test
    void sourcesOfValueNamesTheDatasourcesHoldingTheRetainedValue() {
        org.open4goods.model.attribute.IndexedAttribute attribute = new org.open4goods.model.attribute.IndexedAttribute("K", "Noir");
        org.open4goods.model.attribute.SourcedAttribute a = new org.open4goods.model.attribute.SourcedAttribute();
        a.setDataSourcename("eprel");
        a.setValue(" noir ");
        org.open4goods.model.attribute.SourcedAttribute b = new org.open4goods.model.attribute.SourcedAttribute();
        b.setDataSourcename("rakuten.com");
        b.setValue("Blanc");
        attribute.setSource(new java.util.HashSet<>(java.util.List.of(a, b)));

        org.assertj.core.api.Assertions.assertThat(attribute.sourcesOfValue("Noir")).containsExactly("eprel");
        org.assertj.core.api.Assertions.assertThat(attribute.sourcesOfValue(null)).isEmpty();
    }

	/** GOU-3106: removing EPREL takes away a brand it alone vouched for; another source's brand takes the slot. */
	@Test
	void removeEprelDataHandsTheBrandSlotToAnotherSource() {
		Product product = new Product(190198746078L);
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "TELCOS S. R. O.");
		product.getAkaBrands().put("eprel", "TELCOS S. R. O.");
		product.getAkaBrands().put("merchant.com", "APPLE");

		product.removeDatasourceData("eprel");

		assertEquals("APPLE", product.brand());
		assertFalse(product.getAkaBrands().containsKey("eprel"));
	}

	@Test
	void removeEprelDataKeepsABrandAnotherSourceVouchesFor() {
		Product product = new Product(123L);
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "SAMSUNG");
		product.getAkaBrands().put("eprel", "SAMSUNG");
		product.getAkaBrands().put("merchant.com", "SAMSUNG");

		product.removeDatasourceData("eprel");

		assertEquals("SAMSUNG", product.brand());
	}

	@Test
	void forgetModelRemovesTheLearnedAlternateModelOnly() {
		Product product = new Product(1L);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "PBBM0002SE");
		product.addModel("g17 power  (XT2623-4)", ModelCandidateSource.EPREL);

		assertTrue(product.forgetModel("g17 power  (XT2623-4)", ModelCandidateSource.EPREL));

		assertEquals("PBBM0002SE", product.model());
		assertTrue(product.getAkaModels().isEmpty());
		assertFalse(product.forgetModel("g17 power  (XT2623-4)", ModelCandidateSource.EPREL));
	}

	@Test
	void forgetTechnicalModelElectsTheRealAlternateModel() {
		Product product = new Product(1L);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "802.11AX");
		product.getAkaModels().addAll(List.of("DDR5-SDRAM", "I5-13420H", "83GW00HUFR"));

		assertTrue(product.forgetTechnicalModel());

		assertEquals("83GW00HUFR", product.model());
		assertTrue(product.getAkaModels().isEmpty());
		assertFalse(product.forgetTechnicalModel());
	}

	@Test
	void forgetTechnicalModelLeavesNoModelWithoutRealAlternate() {
		Product product = new Product(1L);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "802.11BE");
		product.getAkaModels().add("DDR5-SDRAM");

		assertTrue(product.forgetTechnicalModel());

		assertNull(product.model());
		assertTrue(product.getAkaModels().isEmpty());
	}

	@Test
	void forgetTechnicalModelKeepsTheReferenceAfterCategoryWords() {
		Product product = new Product(1L);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "ORDINATEUR PORTABLE T460");

		assertTrue(product.forgetTechnicalModel());

		assertEquals("T460", product.model());
		assertTrue(product.getAkaModels().isEmpty());
		assertFalse(product.forgetTechnicalModel());
	}

	@Test
	void forgetTechnicalModelReplacesCategoryWordsOrShopNameByTheAlternateModel() {
		for (String stored : List.of("PC PORTABLE", "ULTRABOOK", "PORTABLE-15.6", "123CONSOMMABLES")) {
			Product product = new Product(1L);
			product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, stored);
			product.getAkaModels().add("20FN003LFR");

			assertTrue(product.forgetTechnicalModel(), stored);

			assertEquals("20FN003LFR", product.model(), stored);
			assertTrue(product.getAkaModels().isEmpty(), stored);
		}
	}

	@Test
	void technicalTokenFromATitleIsNeverAddedAsModel() {
		Product product = new Product(1L);
		product.addModel("DDR5-SDRAM");
		product.forceModel("802.11AX");
		assertNull(product.model());

		product.addModel("83UU001CFR");
		assertEquals("83UU001CFR", product.model());
		assertFalse(product.forgetTechnicalModel());
	}

	@Test
	void forgetModelElectsTheCanonicalModelAgain() {
		Product product = new Product(1L);
		product.addModel("MRK-NX1", ModelCandidateSource.EPREL);
		product.getAkaModels().add("MRK-LX1");

		assertTrue(product.forgetModel("MRK-NX1", ModelCandidateSource.EPREL));

		assertEquals("MRK-LX1", product.model());
		assertFalse(product.getAkaModels().contains("MRK-NX1"));
	}

	@Test
	void forgetEprelBrandFallsBackToTheMerchantBrand() {
		Product product = new Product(1L);
		EprelProduct eprel = new EprelProduct();
		eprel.setSupplierOrTrademark("Samsung");
		product.setEprelDatas(eprel);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "SAMSUNG");
		product.getAkaBrands().put("fnac.com", "MULAN");

		assertTrue(product.forgetEprelBrand());

		assertEquals("MULAN", product.brand());
	}

	@Test
	void forgetEprelBrandKeepsABrandAMerchantGivesToo() {
		Product product = new Product(1L);
		EprelProduct eprel = new EprelProduct();
		eprel.setSupplierOrTrademark("Samsung");
		product.setEprelDatas(eprel);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "SAMSUNG");
		product.getAkaBrands().put("fnac.com", "SAMSUNG");

		assertFalse(product.forgetEprelBrand());

		assertEquals("SAMSUNG", product.brand());
	}

	/** GOU-4248: OUKITEL 6941749896902, attached to its EPREL record of model C69 (prod, 14/12/2026). */
	private static Product withEprelRecord(String modelIdentifier) {
		Product product = new Product(6941749896902L);
		EprelProduct eprel = new EprelProduct();
		eprel.setSupplierOrTrademark("OUKITEL");
		eprel.setModelIdentifier(modelIdentifier);
		eprel.setGtinIdentifier("6941749896902");
		product.setEprelDatas(eprel);
		return product;
	}

	@Test
	void addModelStillRejectsShortEprelModels() {
		// the global minimum length and the storage rules are unchanged
		for (String model : new String[] { "C69", "G6", "CONSTRUCTION 3 5G", "02428" }) {
			Product product = withEprelRecord(model);
			product.addModel(model, ModelCandidateSource.EPREL);
			product.promoteModel(model, ModelCandidateSource.EPREL);
			assertNull(product.model(), model);
		}
	}

	@Test
	void adoptEprelRecordModelTakesTheAttachedRecordModel() {
		for (String model : new String[] { "C69", "G6", "T8", "CONSTRUCTION 3 5G", "02428" }) {
			Product product = withEprelRecord(model);
			assertTrue(product.adoptEprelRecordModel(), model);
			assertEquals(model, product.model());
			assertTrue(product.getAkaModels().isEmpty());
			assertFalse(product.adoptEprelRecordModel(), model);
		}
	}

	@Test
	void curatedModelIsShownButNeverProvenNorAlternate() {
		Product product = new Product(1L);

		assertFalse(product.adoptCuratedModel(null));
		assertTrue(product.adoptCuratedModel("7733701735"));

		assertEquals("7733701735", product.model());
		assertNull(product.provenModel());
		assertTrue(product.getAkaModels().isEmpty());
		product.forgetModel("7733701735", ModelCandidateSource.EPREL);
		assertEquals("7733701735", product.model(), "only forgetCuratedModel removes it");
		assertEquals("7733701735", product.forgetCuratedModel());
		assertNull(product.model());
		assertFalse(product.getDatasourceCodes().containsKey(Product.CURATED_MODEL_CODE));
		assertNull(product.forgetCuratedModel());
	}

	@Test
	void anotherSourceTakesThePlaceOfTheCuratedModel() {
		// the same value from a merchant is evidence, and no longer leaves with the table
		for (String model : new String[] { "MSAGAU-09HRDN8", "CLIMATE3000I" }) {
			Product added = new Product(1L);
			added.adoptCuratedModel("CLIMATE3000I");
			added.addModel(model, ModelCandidateSource.DATASOURCE_REFERENTIAL);
			Product promoted = new Product(2L);
			promoted.adoptCuratedModel("CLIMATE3000I");
			promoted.promoteModel(model, ModelCandidateSource.EPREL);

			for (Product product : new Product[] { added, promoted }) {
				assertEquals(model, product.model());
				assertEquals(model, product.provenModel());
				assertTrue(product.getAkaModels().isEmpty());
				assertNull(product.forgetCuratedModel());
				assertFalse(product.adoptCuratedModel("ALYS NET 50 MUA1"));
				assertEquals(model, product.model());
			}
		}
	}

	@Test
	void adoptEprelRecordModelNeverReplacesAModel() {
		Product product = withEprelRecord("C69");
		product.addModel("OUKITEL-C69-EU", ModelCandidateSource.DATASOURCE_REFERENTIAL);

		assertFalse(product.adoptEprelRecordModel());

		assertEquals("OUKITEL-C69-EU", product.model());
		assertFalse(product.getAkaModels().contains("C69"));
	}

	@Test
	void adoptEprelRecordModelLeavesTheStorageRulesDecide() {
		Product product = withEprelRecord("SM-A566B/DS");

		assertFalse(product.adoptEprelRecordModel());
		assertNull(product.model());
	}

	@Test
	void adoptEprelRecordModelIgnoresARecordOfAnotherGtin() {
		Product product = withEprelRecord("C69");
		product.getEprelDatas().setGtinIdentifier("6941749874283");

		assertFalse(product.adoptEprelRecordModel());
		assertNull(product.model());
	}

	@Test
	void forgetEprelRecordModelRemovesTheRecordModelOnly() {
		Product product = withEprelRecord("02142");
		assertTrue(product.adoptEprelRecordModel());

		assertTrue(product.forgetEprelRecordModel());
		assertNull(product.model());
		assertFalse(product.forgetEprelRecordModel());

		product.addModel("OUKITEL-C69-EU", ModelCandidateSource.DATASOURCE_REFERENTIAL);
		assertFalse(product.forgetEprelRecordModel());
		assertEquals("OUKITEL-C69-EU", product.model());

		product.setEprelDatas(null);
		assertFalse(product.forgetEprelRecordModel());
	}

	@Test
	void forgetEprelRecordModelElectsTheAlternateModelLeft() {
		Product product = withEprelRecord("02142");
		assertTrue(product.adoptEprelRecordModel());
		product.getAkaModels().add("OUKITEL-C69-EU");

		assertTrue(product.forgetEprelRecordModel());

		assertEquals("OUKITEL-C69-EU", product.model());
		assertFalse(product.getAkaModels().contains("OUKITEL-C69-EU"));
	}

	@Test
	void adoptEprelRecordModelNeedsARecord() {
		Product product = new Product(6941749896902L);

		assertFalse(product.adoptEprelRecordModel());
		assertNull(product.model());
	}

	/** GOU-5540: the cover without added text can be smaller than the image with text of its group. */
	@Test
	void theCoverStandsForItsGroupAndComesFirst() throws Exception {
		Resource promo = image("promo", 0, 1200);
		Resource clean = image("clean", 0, 700);
		Resource back = image("back", 1, 900);
		Resource backSmall = image("back-small", 1, 500);
		Product product = new Product(1L);
		product.getResources().addAll(List.of(promo, clean, back, backSmall));

		assertEquals(List.of(promo, back), product.images());

		product.setCoverImagePath(clean.path());
		assertEquals(List.of(clean, back), product.images());

		product.setCoverImagePath(back.path());
		assertEquals(List.of(back, promo), product.images());

		product.setCoverImagePath("/icons/no-image.png");
		assertEquals(List.of(promo, back), product.images());
	}

	private static Resource image(String name, int group, int size) throws Exception {
		Resource image = new Resource("https://example.test/" + name + ".jpg");
		image.setResourceType(ResourceType.IMAGE);
		image.setFileName("product");
		image.setCacheKey(name);
		image.setGroup(group);
		image.setImageInfo(new ImageInfo());
		image.getImageInfo().setWidth(size);
		image.getImageInfo().setHeight(size);
		return image;
	}
}
