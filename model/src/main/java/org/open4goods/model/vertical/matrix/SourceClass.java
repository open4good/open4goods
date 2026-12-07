package org.open4goods.model.vertical.matrix;

import java.util.Locale;

/**
 * A group of datasources trusted alike for an attribute (ADR 0024, section 3), written {@code EPREL},
 * {@code MERCHANT} or {@code REGISTRY:<reference-dataset id>} in a matrix.
 *
 * @param kind the kind of source
 * @param name the reference dataset id for {@link SourceKind#REGISTRY}, {@code null} otherwise
 */
public record SourceClass(SourceKind kind, String name) {

	private static final String SEPARATOR = ":";

	public SourceClass {
		if (kind == null) {
			throw new IllegalArgumentException("A source class needs a kind");
		}
		if ((kind == SourceKind.REGISTRY) == (name == null || name.isBlank())) {
			throw new IllegalArgumentException(kind == SourceKind.REGISTRY
					? "A REGISTRY source class needs a reference dataset id (REGISTRY:<id>)"
					: kind + " takes no name");
		}
	}

	/**
	 * @param kind a kind without name
	 * @return the source class of that kind
	 */
	public static SourceClass of(SourceKind kind) {
		return new SourceClass(kind, null);
	}

	/**
	 * @param datasetId the reference dataset id
	 * @return the {@code REGISTRY:<datasetId>} source class
	 */
	public static SourceClass registry(String datasetId) {
		return new SourceClass(SourceKind.REGISTRY, datasetId);
	}

	/**
	 * Reads the matrix notation of a source class.
	 *
	 * @param value {@code EPREL}, {@code REGISTRY:fr-indice-reparabilite}...
	 * @return the source class
	 * @throws IllegalArgumentException when the value is blank or names no known kind
	 */
	public static SourceClass parse(String value) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("Blank source class");
		}
		String trimmed = value.trim();
		int separator = trimmed.indexOf(SEPARATOR);
		String kind = separator < 0 ? trimmed : trimmed.substring(0, separator);
		String name = separator < 0 ? null : trimmed.substring(separator + 1).trim();
		try {
			return new SourceClass(SourceKind.valueOf(kind.toUpperCase(Locale.ROOT)), name);
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("Unknown source class '" + value + "': " + e.getMessage(), e);
		}
	}

	@Override
	public String toString() {
		return name == null ? kind.name() : kind.name() + SEPARATOR + name;
	}
}
