package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Variants of one model in a vertical (ADR 0031): switches of the readers, off by default, and the vocabulary that
 * reads the commercial name, the capacities and the shade in the offer titles. No word of it is written in code.
 *
 * <p>The batch computes names, proof and lines whatever the switches ({@code VariantLines}), in a vertical whose
 * matrix declares a {@code variantAxis}. Words are compared ignoring case, accents and punctuation.</p>
 */
public class VariantsConfig {

	/** Whether the readers show lines in the lists, swatches and grid on the page, and join the exact duplicates. */
	private boolean enabled = false;

	/** Whether the readers send variants to Google: {@code ProductGroup}, canonical of exact duplicates, feed group. */
	private boolean google = false;

	/** Words that never belong to a name: {@code smartphone}, {@code téléphone}, operators, {@code bundle}. */
	private List<String> genericWords = new ArrayList<>();

	/** Vocabulary of a brand, by brand as {@code ProductDuplicateGroups.normaliseBrand} gives it. */
	private Map<String, BrandVocabulary> brands = new LinkedHashMap<>();

	/** Words after the first word with a digit that still belong to the name: {@code Pro}, {@code +}, {@code Ultra}. */
	private List<String> suffixes = new ArrayList<>();

	/**
	 * Words that may follow a name without changing the model: {@code écran}, {@code Android}, {@code Enterprise}. Any
	 * other word there, in at least half of the titles of a page that give a name, may be a suffix missing
	 * from {@link #suffixes}: the page is not proven. A word that names another model must not be added here.
	 */
	private List<String> followingWords = new ArrayList<>();

	/**
	 * Network words ({@code 5G}, {@code 4G}): part of the name only where two of them follow the same name in the
	 * vertical, dropped elsewhere.
	 */
	private List<String> networkWords = new ArrayList<>();

	/** Units after a number that make it a measure, not a name: {@code mAh}, {@code MP}, {@code Hz}. */
	private List<String> measureUnits = new ArrayList<>();

	/** Units of a capacity, with their factor to the unit of the axes: {@code Go: 1}, {@code To: 1024}. */
	private Map<String, Double> capacityUnits = new LinkedHashMap<>();

	/** Storage steps of the vertical: a stored storage outside them is not plausible. */
	private List<Double> plausibleStorage = new ArrayList<>();

	/** Largest memory: in {@code 8 + 256} or {@code 8/256}, the first value is a memory up to it. */
	private Double maxMemory;

	/** Largest memory with its virtual part: {@code 36 Go}, {@code 12 + 24 Go}. Above it, a capacity says nothing. */
	private Double maxExtendedMemory;

	/** Words after a capacity, or just before it, that make it a memory: {@code RAM}. */
	private List<String> memoryWords = new ArrayList<>();

	/** Words before a capacity that make it a memory card limit, not read: {@code jusqu'à}, {@code microSD}. */
	private List<String> memoryCardWords = new ArrayList<>();

	/** Words after a capacity that make it a virtual memory, not read: {@code virtuelle}, {@code étendue}. */
	private List<String> virtualMemoryWords = new ArrayList<>();

	/**
	 * Colour phrases of the titles, with the value of the colour axis they give: {@code bleu nuit: BLUE}. The phrase,
	 * normalised, is the shade; a shorter phrase ({@code bleu}) agrees with every longer one that starts with it.
	 */
	private Map<String, String> shades = new LinkedHashMap<>();

	/**
	 * Phrases of a title that sells the phone with something else: {@code pack}, {@code + coque}. A page with one in at
	 * least half of its titles is never the same product as another page.
	 */
	private List<String> packWords = new ArrayList<>();

	/**
	 * Words after a {@code +} that do not make a pack: {@code eSIM}, {@code SD}. Any other word after a {@code +} apart
	 * from the word before it counts as {@link #packWords}, except a network word, a memory, a memory card or a shade.
	 */
	private List<String> plusWords = new ArrayList<>();

	/**
	 * Words that name another product wherever they are in a title: {@code leitzphone}, {@code factice}. A page with one
	 * in at least half of its titles is not proven.
	 */
	private List<String> otherProductWords = new ArrayList<>();

	/**
	 * Vocabulary of one brand.
	 */
	public static class BrandVocabulary {

		/** Family words a title may give or leave out before the name: {@code Galaxy}, {@code iPhone}. */
		private List<String> optionalWords = new ArrayList<>();

		/** Family words that are part of the name, even when they are also generic: {@code Redmi Note}, {@code Edge}. */
		private List<String> keptWords = new ArrayList<>();

		/**
		 * Regular expression of a clean manufacturer code ({@code SM-[A-Z][0-9]{3}[A-Z]?}), matched on the title in upper
		 * case without accents and cut at its first {@code /}; {@code null} when the brand has none.
		 */
		private String codePattern;

		public List<String> getOptionalWords() {
			return optionalWords;
		}

		public void setOptionalWords(List<String> optionalWords) {
			this.optionalWords = optionalWords == null ? new ArrayList<>() : optionalWords;
		}

		public List<String> getKeptWords() {
			return keptWords;
		}

		public void setKeptWords(List<String> keptWords) {
			this.keptWords = keptWords == null ? new ArrayList<>() : keptWords;
		}

		public String getCodePattern() {
			return codePattern;
		}

		public void setCodePattern(String codePattern) {
			this.codePattern = codePattern;
		}
	}

	/**
	 * @return whether the readers show the lines and join the exact duplicates
	 */
	public boolean isEnabled() {
		return enabled;
	}

	/**
	 * @param enabled whether the readers show the lines and join the exact duplicates
	 */
	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	/**
	 * @return whether the readers send the variants to Google
	 */
	public boolean isGoogle() {
		return google;
	}

	/**
	 * @param google whether the readers send the variants to Google
	 */
	public void setGoogle(boolean google) {
		this.google = google;
	}

	public List<String> getGenericWords() {
		return genericWords;
	}

	public void setGenericWords(List<String> genericWords) {
		this.genericWords = genericWords == null ? new ArrayList<>() : genericWords;
	}

	public Map<String, BrandVocabulary> getBrands() {
		return brands;
	}

	public void setBrands(Map<String, BrandVocabulary> brands) {
		this.brands = brands == null ? new LinkedHashMap<>() : brands;
	}

	public List<String> getSuffixes() {
		return suffixes;
	}

	public void setSuffixes(List<String> suffixes) {
		this.suffixes = suffixes == null ? new ArrayList<>() : suffixes;
	}

	public List<String> getNetworkWords() {
		return networkWords;
	}

	public void setNetworkWords(List<String> networkWords) {
		this.networkWords = networkWords == null ? new ArrayList<>() : networkWords;
	}

	public List<String> getMeasureUnits() {
		return measureUnits;
	}

	public void setMeasureUnits(List<String> measureUnits) {
		this.measureUnits = measureUnits == null ? new ArrayList<>() : measureUnits;
	}

	public Map<String, Double> getCapacityUnits() {
		return capacityUnits;
	}

	public void setCapacityUnits(Map<String, Double> capacityUnits) {
		this.capacityUnits = capacityUnits == null ? new LinkedHashMap<>() : capacityUnits;
	}

	public List<Double> getPlausibleStorage() {
		return plausibleStorage;
	}

	public void setPlausibleStorage(List<Double> plausibleStorage) {
		this.plausibleStorage = plausibleStorage == null ? new ArrayList<>() : plausibleStorage;
	}

	public Double getMaxMemory() {
		return maxMemory;
	}

	public void setMaxMemory(Double maxMemory) {
		this.maxMemory = maxMemory;
	}

	public Double getMaxExtendedMemory() {
		return maxExtendedMemory;
	}

	public void setMaxExtendedMemory(Double maxExtendedMemory) {
		this.maxExtendedMemory = maxExtendedMemory;
	}

	public List<String> getMemoryWords() {
		return memoryWords;
	}

	public void setMemoryWords(List<String> memoryWords) {
		this.memoryWords = memoryWords == null ? new ArrayList<>() : memoryWords;
	}

	public List<String> getMemoryCardWords() {
		return memoryCardWords;
	}

	public void setMemoryCardWords(List<String> memoryCardWords) {
		this.memoryCardWords = memoryCardWords == null ? new ArrayList<>() : memoryCardWords;
	}

	public List<String> getVirtualMemoryWords() {
		return virtualMemoryWords;
	}

	public void setVirtualMemoryWords(List<String> virtualMemoryWords) {
		this.virtualMemoryWords = virtualMemoryWords == null ? new ArrayList<>() : virtualMemoryWords;
	}

	public Map<String, String> getShades() {
		return shades;
	}

	public void setShades(Map<String, String> shades) {
		this.shades = shades == null ? new LinkedHashMap<>() : shades;
	}

	public List<String> getFollowingWords() {
		return followingWords;
	}

	public void setFollowingWords(List<String> followingWords) {
		this.followingWords = followingWords == null ? new ArrayList<>() : followingWords;
	}

	public List<String> getPackWords() {
		return packWords;
	}

	public void setPackWords(List<String> packWords) {
		this.packWords = packWords == null ? new ArrayList<>() : packWords;
	}

	public List<String> getPlusWords() {
		return plusWords;
	}

	public void setPlusWords(List<String> plusWords) {
		this.plusWords = plusWords == null ? new ArrayList<>() : plusWords;
	}

	public List<String> getOtherProductWords() {
		return otherProductWords;
	}

	public void setOtherProductWords(List<String> otherProductWords) {
		this.otherProductWords = otherProductWords == null ? new ArrayList<>() : otherProductWords;
	}
}
