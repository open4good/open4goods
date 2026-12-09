package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.List;

/**
 * Reading of a {@code NUMERIC} attribute from the offer titles of a product ({@code offerNames}), used only when no
 * datasource gave a value that could be indexed (GOU-3033).
 *
 * <p>Each distinct title (compared without case) votes with one value: a match of one of the {@link #patterns},
 * read by the parser of the attribute (unit factors, tokens, bounds), so that "1 To" gives 1024 like a datasource
 * value would. The value elected must hold a strict majority of the titles that gave a value, and at least
 * {@link #minVotes} of them; otherwise the attribute stays absent.
 * <p>When the current offers of the product give a value, each merchant votes once instead, with the majority of its
 * own titles, and {@link #minVotes} counts merchants (GOU-4036).
 */
public class AttributeTitleExtractionConfig {

	/**
	 * Regular expressions tried on each title, case-insensitive. A match must expose a named group {@code value} (the
	 * number) and may expose a named group {@code unit}, appended to the number before parsing.
	 */
	private List<String> patterns = new ArrayList<>();

	/**
	 * Words that discard a match when they are the word just before it, compared without case or accent ("RAM" in
	 * "RAM 6 Go", "SD" in "SD 1 To"). A word also listed in {@link #ignoredWordsAfter} that sits between two matches
	 * qualifies the smaller one only: in "6 Go RAM 128 Go" and "512Go RAM 12 Go", the larger value votes.
	 */
	private List<String> ignoredWordsBefore = new ArrayList<>();

	/** Words that discard a match when they are the word just after it ("RAM" in "8 Go RAM"). */
	private List<String> ignoredWordsAfter = new ArrayList<>();

	/**
	 * Words skipped, like the separators, between a match and an ignored word, compared without case or accent:
	 * with "DE", "12 Go de RAM" is "12 Go RAM". The apostrophe of "d'" is a separator, so "D" covers it.
	 */
	private List<String> linkingWords = new ArrayList<>();

	/**
	 * When set, two different values separated only by a slash, the larger at most this many times the smaller, are
	 * values offered as alternatives ("256 Go/512 Go"): the title then gives no value, neither for the vote nor for
	 * {@link #excludeMismatchedOffers} (GOU-4059). A larger ratio reads as two quantities ("6Go/128Go", RAM then
	 * storage). Values discarded by an ignored word or rejected by the parser take no part. Off when {@code null}.
	 */
	private Double alternativeMaxRatio;

	/** Value of a title that votes when several matches are read from it. */
	private TitleValueSelection selection = TitleValueSelection.LARGEST;

	/** Minimum number of titles, or of merchants of the current offers, that must vote for the elected value. */
	private int minVotes = 1;

	/**
	 * When true, the price aggregation drops a current offer whose title gives another value than the one indexed on
	 * its product, provided a datasource other than the merchant of the offer carries the indexed value (GOU-4045).
	 * Off by default.
	 */
	private boolean excludeMismatchedOffers = false;

	/** Value of a title that votes when several matches are read from it. */
	public enum TitleValueSelection {
		/** The largest value, for a capacity written next to a smaller one ("6Go/128Go" gives 128). */
		LARGEST,
		/** The first value in the title. */
		FIRST
	}

	public List<String> getPatterns() {
		return patterns;
	}

	public void setPatterns(List<String> patterns) {
		this.patterns = patterns == null ? new ArrayList<>() : patterns;
	}

	public List<String> getIgnoredWordsBefore() {
		return ignoredWordsBefore;
	}

	public void setIgnoredWordsBefore(List<String> ignoredWordsBefore) {
		this.ignoredWordsBefore = ignoredWordsBefore == null ? new ArrayList<>() : ignoredWordsBefore;
	}

	public List<String> getIgnoredWordsAfter() {
		return ignoredWordsAfter;
	}

	public void setIgnoredWordsAfter(List<String> ignoredWordsAfter) {
		this.ignoredWordsAfter = ignoredWordsAfter == null ? new ArrayList<>() : ignoredWordsAfter;
	}

	public List<String> getLinkingWords() {
		return linkingWords;
	}

	public void setLinkingWords(List<String> linkingWords) {
		this.linkingWords = linkingWords == null ? new ArrayList<>() : linkingWords;
	}

	public Double getAlternativeMaxRatio() {
		return alternativeMaxRatio;
	}

	public void setAlternativeMaxRatio(Double alternativeMaxRatio) {
		this.alternativeMaxRatio = alternativeMaxRatio;
	}

	public TitleValueSelection getSelection() {
		return selection;
	}

	public void setSelection(TitleValueSelection selection) {
		this.selection = selection == null ? TitleValueSelection.LARGEST : selection;
	}

	public int getMinVotes() {
		return minVotes;
	}

	public void setMinVotes(int minVotes) {
		this.minVotes = minVotes;
	}

	public boolean isExcludeMismatchedOffers() {
		return excludeMismatchedOffers;
	}

	public void setExcludeMismatchedOffers(boolean excludeMismatchedOffers) {
		this.excludeMismatchedOffers = excludeMismatchedOffers;
	}
}
