package org.open4goods.api.services.reference;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Family rule of one brand, read in texts normalised by {@link ModelFamilyResolver#normalize(String)}; the rules are
 * declared in {@link ModelFamilyRules}.
 *
 * @param brand      canonical brand, such as {@code ASUS}
 * @param aliases    normalised brand names of the rule ({@code ASUSTEK} for ASUS)
 * @param markers    series names or codes proper to the brand, read when the declared brand is a merchant or missing;
 *                   {@code null} when none
 * @param ignored    removed before reading a family ({@code 90NB...} part numbers), {@code null} when none
 * @param families   family extractors, by priority: the first with a match gives the key
 * @param regulatory regulatory model extractor ({@code HSN-Q38C-4}), {@code null} when none
 * @param listed     {@code true} when a registry value of the brand lists models separated by commas, each a model of
 *                   its own (TCO {@code model_name} {@code NP760XJG, NP764BJG, ...}): see
 *                   {@link ModelFamilyResolver#listedModels}
 * @param machineType machine type read in the normalised texts, group 1 ({@code 21U2} in {@code 21U2002SFR}),
 *                    beside the family key that several types share ({@code THINKPAD E14 GEN 7}): see
 *                    {@link ModelFamilyResolver#machineTypes}; {@code null} when the brand has none
 */
public record ModelFamilyRule(String brand, List<String> aliases, Pattern markers, Pattern ignored,
		List<Extractor> families, Extractor regulatory, boolean listed, Pattern machineType) {

	/** A rule whose registry values each name one model, or whose first model stands for the list (ASUS). */
	public ModelFamilyRule(String brand, List<String> aliases, Pattern markers, Pattern ignored, List<Extractor> families,
			Extractor regulatory) {
		this(brand, aliases, markers, ignored, families, regulatory, false, null);
	}

	/** A rule without machine type. */
	public ModelFamilyRule(String brand, List<String> aliases, Pattern markers, Pattern ignored, List<Extractor> families,
			Extractor regulatory, boolean listed) {
		this(brand, aliases, markers, ignored, families, regulatory, listed, null);
	}

	/**
	 * A pattern and the key it gives for a match.
	 *
	 * @param pattern pattern
	 * @param key     key of a match, {@code null} to skip that match
	 */
	public record Extractor(Pattern pattern, Function<MatchResult, String> key) {

		/** @return the key of the first match kept, empty when none */
		public Optional<String> first(String normalizedText) {
			Matcher matcher = pattern.matcher(normalizedText);
			while (matcher.find()) {
				String found = key.apply(matcher);
				if (found != null) {
					return Optional.of(found);
				}
			}
			return Optional.empty();
		}
	}

	/** @return {@code true} when the normalised brand is an alias, or starts with one ({@code HP INC}) */
	public boolean names(String normalizedBrand) {
		return aliases.stream().anyMatch(alias -> normalizedBrand.equals(alias) || normalizedBrand.startsWith(alias + " "));
	}

	/** @return {@code true} when the normalised text carries a marker of the brand */
	public boolean recognises(String normalizedText) {
		return markers != null && markers.matcher(normalizedText).find();
	}

	/** @return the family key of the normalised text, empty when none */
	public Optional<String> family(String normalizedText) {
		String text = ignored == null ? normalizedText : ignored.matcher(normalizedText).replaceAll(" ");
		return families.stream().map(extractor -> extractor.first(text)).flatMap(Optional::stream).findFirst();
	}

	/** @return the regulatory model of the normalised text, never read as a family key, empty when none */
	public Optional<String> regulatoryModel(String normalizedText) {
		return regulatory == null ? Optional.empty() : regulatory.first(normalizedText);
	}

	/** @return the machine types written in the normalised text, empty when none or without machine type */
	public Set<String> machineTypes(String normalizedText) {
		Set<String> types = new TreeSet<>();
		if (machineType != null) {
			Matcher matcher = machineType.matcher(normalizedText);
			while (matcher.find()) {
				types.add(matcher.group(1));
			}
		}
		return types;
	}
}
