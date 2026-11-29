package org.open4goods.commons.config.yml.datasource;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Reading options of an XML product feed ({@link FeedFormat#XML}).
 * <p>
 * Each element whose local name is one of {@link #itemElements} (case-insensitive) is a product. Its descendants
 * become the columns of a CSV-like row: a child element gives a column named after its local name ({@code g:gtin}
 * gives {@code gtin}), a nested element joins the local names with {@code _} ({@code price_amount}), an attribute
 * adds {@code _} and its name ({@code price_currency}). The CSV column mapping then applies unchanged.
 * </p>
 * <p>
 * DTDs and entities are always refused. The limits below bound what a feed can make the reader hold in memory.
 * </p>
 */
public class XmlFeedProperties {

	/** Local names of the product elements, case-insensitive. */
	private Set<String> itemElements = new LinkedHashSet<>(List.of("product", "produit", "item", "entry", "offer"));

	/** Maximum element depth in the document. */
	private int maxDepth = 32;

	/** Maximum number of characters of a value (element text or attribute). */
	private int maxValueLength = 1_000_000;

	/** Maximum number of columns of a product. */
	private int maxColumns = 500;

	/** Maximum size of the (decompressed) XML file, in bytes. */
	private long maxFileSize = 2L * 1024 * 1024 * 1024;

	public Set<String> getItemElements() {
		return itemElements;
	}

	public void setItemElements(Set<String> itemElements) {
		this.itemElements = itemElements;
	}

	public int getMaxDepth() {
		return maxDepth;
	}

	public void setMaxDepth(int maxDepth) {
		this.maxDepth = maxDepth;
	}

	public int getMaxValueLength() {
		return maxValueLength;
	}

	public void setMaxValueLength(int maxValueLength) {
		this.maxValueLength = maxValueLength;
	}

	public int getMaxColumns() {
		return maxColumns;
	}

	public void setMaxColumns(int maxColumns) {
		this.maxColumns = maxColumns;
	}

	public long getMaxFileSize() {
		return maxFileSize;
	}

	public void setMaxFileSize(long maxFileSize) {
		this.maxFileSize = maxFileSize;
	}
}
