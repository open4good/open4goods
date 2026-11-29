package org.open4goods.commons.config.yml.datasource;

/**
 * Format of the product feed files of a {@link CsvDataSourceProperties} datasource.
 */
public enum FeedFormat {

	/** Delimited text file, dialect detected or set in YAML (default). */
	CSV,

	/** XML file with one element per product, read as a stream (see {@link XmlFeedProperties}). */
	XML
}
