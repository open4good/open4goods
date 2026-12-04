package org.open4goods.api.services.completion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.open4goods.api.config.yml.EprelMatchingProperties.BrandReferenceSuffixes;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Compiled closed list of reference suffixes per brand ({@code eprel-matching.brand-reference-suffixes}, GOU-3282).
 *
 * <p>A suffix is a regular expression matched case-insensitively at the end of the trimmed reference. One suffix is
 * removed, and only when the rest, trailing separators removed, is still a model code
 * ({@link ProductModelCandidateHelper#isPersistableModelCandidate}).
 */
final class ReferenceSuffixTable {

	private static final Logger LOGGER = LoggerFactory.getLogger(ReferenceSuffixTable.class);
	private static final Pattern TRAILING_SEPARATORS = Pattern.compile("[-_/ .]+$");

	/**
	 * A reference without its suffix.
	 *
	 * @param reference the rest of the reference
	 * @param rank      position of the suffix in the list of the brand, the preferred one 0
	 */
	record Stripped(String reference, int rank) {
	}

	private record Entry(List<String> brands, List<Pattern> catalogue, List<Pattern> eprel) {
	}

	private final List<Entry> entries;

	ReferenceSuffixTable(List<BrandReferenceSuffixes> table) {
		List<Entry> compiled = new ArrayList<>();
		for (BrandReferenceSuffixes brandSuffixes : table == null ? List.<BrandReferenceSuffixes>of() : table) {
			List<String> brands = brandSuffixes.getBrands().stream()
					.map(ProductModelCandidateHelper::normalizePhrase)
					.filter(Objects::nonNull)
					.toList();
			compiled.add(new Entry(brands, compile(brandSuffixes.getCatalogue()), compile(brandSuffixes.getEprel())));
		}
		this.entries = List.copyOf(compiled);
	}

	/**
	 * Returns the catalogue references without a catalogue suffix of the brand, those already among the references
	 * (compact form) left out.
	 *
	 * @param brand      catalogue brand
	 * @param references catalogue references, in priority order
	 * @return the references without suffix, in the order of the references, empty when none
	 */
	List<String> catalogueReferences(String brand, Collection<String> references) {
		Optional<Entry> entry = entry(brand);
		if (entry.isEmpty() || entry.get().catalogue().isEmpty() || references == null) {
			return List.of();
		}
		Set<String> known = new LinkedHashSet<>();
		references.stream().map(ProductModelCandidateHelper::compactModel).filter(Objects::nonNull).forEach(known::add);
		List<String> stripped = new ArrayList<>();
		for (String reference : references) {
			strip(reference, entry.get().catalogue()).map(Stripped::reference)
					.filter(rest -> known.add(ProductModelCandidateHelper.compactModel(rest)))
					.ifPresent(stripped::add);
		}
		return stripped;
	}

	/**
	 * Returns an EPREL model without the EPREL suffix of its supplier.
	 *
	 * @param supplier EPREL supplier or trademark
	 * @param model    EPREL model identifier
	 * @return the model without suffix and the rank of the suffix, empty when no suffix of the supplier applies
	 */
	Optional<Stripped> eprelModel(String supplier, String model) {
		return entry(supplier).flatMap(entry -> strip(model, entry.eprel()));
	}

	private Optional<Entry> entry(String brand) {
		String normalized = ProductModelCandidateHelper.normalizePhrase(brand);
		if (normalized == null) {
			return Optional.empty();
		}
		return entries.stream()
				.filter(entry -> entry.brands().stream()
						.anyMatch(entryBrand -> (" " + normalized + " ").contains(" " + entryBrand + " ")))
				.findFirst();
	}

	private static Optional<Stripped> strip(String reference, List<Pattern> suffixes) {
		if (reference == null || reference.isBlank()) {
			return Optional.empty();
		}
		String trimmed = reference.trim();
		for (int rank = 0; rank < suffixes.size(); rank++) {
			Matcher matcher = suffixes.get(rank).matcher(trimmed);
			if (matcher.find() && matcher.start() > 0) {
				String rest = TRAILING_SEPARATORS.matcher(trimmed.substring(0, matcher.start())).replaceAll("");
				return ProductModelCandidateHelper.isPersistableModelCandidate(rest)
						? Optional.of(new Stripped(rest, rank))
						: Optional.empty();
			}
		}
		return Optional.empty();
	}

	/** Compiles the suffixes anchored at the end; a suffix that does not compile on its own is left out. */
	private static List<Pattern> compile(List<String> suffixes) {
		List<Pattern> patterns = new ArrayList<>();
		for (String suffix : suffixes == null ? List.<String>of() : suffixes) {
			try {
				Pattern.compile(suffix);
				patterns.add(Pattern.compile("(?:" + suffix + ")$", Pattern.CASE_INSENSITIVE));
			} catch (PatternSyntaxException | NullPointerException e) {
				LOGGER.error("Ignoring invalid EPREL reference suffix {}", suffix, e);
			}
		}
		return List.copyOf(patterns);
	}
}
