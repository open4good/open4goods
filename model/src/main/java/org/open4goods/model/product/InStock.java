package org.open4goods.model.product;

/**
 * Stock state of an offer. New values go last, and every reader of the product index (front-api, ui) must know a value
 * before the api writes it: an unknown one makes the read of the product fail.
 */
public enum InStock {
	/** The source says nothing of the stock, contradicts itself, or gives a back order. */
	UNKNOWN,
	/** The source says in stock. */
	INSTOCK,
	/** The source says out of stock. */
	OUTOFSTOCK,
	/**
	 * The feed says in stock, but gave the same raw stock value on all the lines of its previous read, which proves
	 * nothing (GOU-5306). The offer is kept and ranked as {@link #INSTOCK}. Decided by the api, never read from a feed.
	 */
	PRESUMED
}
