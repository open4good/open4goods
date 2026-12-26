package org.open4goods.nudgerfrontapi.service.css;

import org.open4goods.model.product.InStock;

/**
 * Stock announced for the headline offers of the products that pass every other rule than
 * {@link CssExclusionReason#UNCONFIRMED_HEADLINE_STOCK} (GOU-4907), the same whether
 * {@code front.css.require-confirmed-stock} is on or off: {@code inStock} products stay eligible with it on, the
 * others are left out. The merchant and delivery rules (GOU-4949) do not change these counts either: a product they
 * leave out still counts here.
 *
 * @param inStock    announced in stock
 * @param unknown    its feed or source does not say, or gives a back order
 * @param outOfStock announced out of stock, without a known quantity of 0 (that one is
 *                   {@link CssExclusionReason#UNUSABLE_HEADLINE_OFFER}, so not counted here)
 * @param neverRead  offer read before the stock state was kept (GOU-4896)
 * @param presumed   said in stock by a feed that says it on every line (GOU-5306); 0 in a report written before
 */
public record CssHeadlineStock(long inStock, long unknown, long outOfStock, long neverRead, long presumed) {

    static final CssHeadlineStock NONE = new CssHeadlineStock(0, 0, 0, 0, 0);

    /**
     * @param status stock state of one more headline offer, null when never read
     * @return these counts with that offer
     */
    CssHeadlineStock plus(InStock status) {
        return switch (status) {
            case null -> new CssHeadlineStock(inStock, unknown, outOfStock, neverRead + 1, presumed);
            case INSTOCK -> new CssHeadlineStock(inStock + 1, unknown, outOfStock, neverRead, presumed);
            case UNKNOWN -> new CssHeadlineStock(inStock, unknown + 1, outOfStock, neverRead, presumed);
            case OUTOFSTOCK -> new CssHeadlineStock(inStock, unknown, outOfStock + 1, neverRead, presumed);
            case PRESUMED -> new CssHeadlineStock(inStock, unknown, outOfStock, neverRead, presumed + 1);
        };
    }
}
