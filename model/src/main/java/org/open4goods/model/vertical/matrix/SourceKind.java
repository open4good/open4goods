package org.open4goods.model.vertical.matrix;

/**
 * Kind of a {@link SourceClass}. Only {@link #REGISTRY} carries a name.
 */
public enum SourceKind {

	/** A reference dataset, named after its id ({@code REGISTRY:fr-indice-reparabilite}). */
	REGISTRY,

	/** The EPREL registry. */
	EPREL,

	/** Icecat open catalogue. */
	ICECAT,

	/** Wikidata claims. */
	WIKIDATA,

	/** Any merchant feed or merchant page. */
	MERCHANT,

	/** Rules reading the offer titles ({@code titleExtraction}). */
	TITLE_RULES,

	/** A model reading the offer titles. */
	TITLE_AI,

	/** A manufacturer source. */
	MANUFACTURER,

	/** A value Nudger derives from other signals ({@code valueDerivation}). */
	COMPUTED,

	/** Every source, in a {@code legacy} matrix only. */
	ANY
}
