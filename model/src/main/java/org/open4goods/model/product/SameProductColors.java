package org.open4goods.model.product;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;

/**
 * Colours that the merchants give in the offer titles, by family (ADR 0027, GOU-5890). Two pages of one model sold in
 * two colours are two articles with two prices, so their offers are never joined.
 *
 * <p>The words and the families come from the vertical ({@code sameProduct.colors}). A word may name several families:
 * merchants call the same oven {@code anthracite}, {@code noir} or {@code gris}. A title that names two families only
 * gives a colour when one of its words links them: {@code gris anthracite} is grey and black, {@code inox et noir} says
 * nothing.</p>
 */
final class SameProductColors {

	/** {@link Evidence#name()} of two pages whose titles give two colours. The values are the families. */
	static final String COLOR = "COLOR";

	/** Families in the order of the vertical, which settles a tie. */
	private final Set<String> families;

	/** Families named by each term, a term being its words. */
	private final Map<List<String>, Set<String>> familiesByTerm;

	private SameProductColors(Set<String> families, Map<List<String>, Set<String>> familiesByTerm) {
		this.families = families;
		this.familiesByTerm = familiesByTerm;
	}

	/**
	 * @param vocabulary terms by family, empty when the vertical compares no colour
	 * @return the reader of the titles of the vertical
	 */
	static SameProductColors of(Map<String, List<String>> vocabulary) {
		Map<List<String>, Set<String>> familiesByTerm = new LinkedHashMap<>();
		vocabulary.forEach((family, terms) -> terms.stream().map(term -> SameProductProof.Words.of(term).words())
				.filter(words -> !words.isEmpty())
				.forEach(words -> familiesByTerm.computeIfAbsent(words, term -> new HashSet<>()).add(family)));
		return new SameProductColors(new LinkedHashSet<>(vocabulary.keySet()), familiesByTerm);
	}

	/**
	 * Read the titles of a page.
	 *
	 * @param titles offer titles
	 * @return number of titles that give each family, in the order of the vertical; empty when no title gives a colour
	 */
	Map<String, Integer> read(Collection<String> titles) {
		if (familiesByTerm.isEmpty()) {
			return Map.of();
		}
		List<Set<String>> readings = titles.stream().map(this::read).toList();
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (String family : families) {
			int count = (int) readings.stream().filter(reading -> reading.contains(family)).count();
			if (count > 0) {
				counts.put(family, count);
			}
		}
		return counts;
	}

	/**
	 * Families named by a title: those of its colour word that covers all the others. Empty without a colour word, or
	 * when no word links the families.
	 */
	private Set<String> read(String title) {
		List<String> words = SameProductProof.Words.of(title).words();
		List<Set<String>> named = familiesByTerm.entrySet().stream()
				.filter(term -> Collections.indexOfSubList(words, term.getKey()) >= 0).map(Map.Entry::getValue).toList();
		return named.stream().filter(term -> named.stream().allMatch(term::containsAll)).findFirst().orElse(Set.of());
	}

	/**
	 * Two pages contradict each other when both give a colour and their most frequent families have none in common. A
	 * single wrong title does not make two colours agree (GOU-5894); a tie agrees with each of its families.
	 *
	 * @param colors      families of the page judged, from {@link #read(Collection)}
	 * @param otherColors families of a page already joined
	 * @param otherGtin   GTIN of that page
	 * @return the contradiction with the most frequent family of each page, the first of the vertical on a tie; empty
	 *         without one
	 */
	static List<Evidence> contradictions(Map<String, Integer> colors, Map<String, Integer> otherColors,
			String otherGtin) {
		if (colors.isEmpty() || otherColors.isEmpty()) {
			return List.of();
		}
		List<String> families = mostFrequent(colors);
		List<String> otherFamilies = mostFrequent(otherColors);
		if (!Collections.disjoint(families, otherFamilies)) {
			return List.of();
		}
		return List.of(new Evidence(EvidenceKind.MEASURE, COLOR, families.getFirst(), otherFamilies.getFirst(),
				otherGtin));
	}

	/** Families of the most titles, several on a tie, in the order of the vertical. */
	private static List<String> mostFrequent(Map<String, Integer> colors) {
		int most = Collections.max(colors.values());
		return colors.entrySet().stream().filter(entry -> entry.getValue() == most).map(Map.Entry::getKey).toList();
	}
}
