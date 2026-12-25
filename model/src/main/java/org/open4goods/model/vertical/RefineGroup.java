package org.open4goods.model.vertical;

import java.util.List;

import org.open4goods.model.Localisable;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A group of the "Refine your choice" column of a category page (GOU-5126).
 *
 * <p>In a vertical YAML, a group holding only its {@code id} takes the group of the same id in {@code _default.yml}.
 *
 * @param id        stable id of the group, unique in its category
 * @param type      what the group offers, {@link Type#OPTIONS} when absent
 * @param title     localised title
 * @param layout    display of the options
 * @param collapsed true when the group is closed on arrival; open when absent
 * @param helpLink  optional link shown with the title
 * @param options   choices of an {@link Type#OPTIONS} group, in display order
 * @param other     optional last choice, opening a filter for the values no option covers
 */
public record RefineGroup(String id, Type type, Localisable<String, String> title, Layout layout, Boolean collapsed,
		HelpLink helpLink, List<Option> options, OtherFilter other) {

	public enum Type {
		/** The sub-categories and subsets listed in {@code options}. */
		@JsonProperty("options")
		OPTIONS,
		/** The conditions of the offers ({@code price.conditions}): new, second-hand. It lists no option. */
		@JsonProperty("condition")
		CONDITION
	}

	public enum Layout {
		@JsonProperty("tiles")
		TILES,
		@JsonProperty("rows")
		ROWS
	}

	/**
	 * A choice: a sub-category or a subset, never both. Its criteria are read there, not copied here.
	 *
	 * @param subCategory id of a sub-category of the vertical
	 * @param subset      id of a subset of the vertical
	 * @param label       short localised label
	 * @param hint        optional localised detail
	 */
	public record Option(String subCategory, String subset, Localisable<String, String> label,
			Localisable<String, String> hint) {
	}

	/**
	 * @param label localised text of the link
	 * @param url   path of a page of the default edition; the other editions show no link
	 */
	public record HelpLink(Localisable<String, String> label, String url) {
	}

	/**
	 * @param label localised label
	 * @param field attribute key of the filter to open, as in {@code technicalFilters}
	 */
	public record OtherFilter(Localisable<String, String> label, String field) {
	}

	/** @return true for a group declared by its id alone, which stands for the default group of this id */
	@JsonIgnore
	public boolean isReference() {
		return type == null && title == null && layout == null && collapsed == null && helpLink == null
				&& options == null && other == null;
	}
}
