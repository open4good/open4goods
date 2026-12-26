package org.open4goods.commons.helper;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.open4goods.model.product.InStock;
import org.slf4j.Logger;

import ch.qos.logback.classic.Level;

/**
 * A simple parser to parse InStock values
 * @author Goulven.Furet
 *
 */
public class InStockParser {

	// TODO : Path from conf
	private static final Logger logger = GenericFileLogger.initLogger("product-stock-parser", Level.INFO, "/opt/open4goods/logs/");


	public static InStock parse(String val) throws InvalidParameterException {

		if (StringUtils.isEmpty(val)) {
			 throw new InvalidParameterException("Cannot evaluate empty InStock value");
		}

		val = val.trim().toUpperCase();

		if (StringUtils.isNumeric(val) && Double.valueOf(val) >= 1.00) {
			return InStock.INSTOCK;
		}

        return switch (val) {
            case "1", "TRUE", "INSTOCK","IN_STOCK", "OUI", "YES", "AVAILABLE", "DISPONIBLE", "EN STOCK", "HTTP://SCHEMA.ORG/INSTOCK", "IN STOCK", "HTTPS://SCHEMA.ORG/INSTOCK",
                 // German (GOU-5095), umlauts written as such or as "AE" and "UE"
                 "JA", "AUF LAGER", "AB LAGER", "LAGERND", "VORRÄTIG", "VORRAETIG", "VERFÜGBAR", "VERFUEGBAR", "LIEFERBAR",
                 "SOFORT LIEFERBAR", "SOFORT VERFÜGBAR", "SOFORT VERFUEGBAR", "AUF LAGER, SOFORT LIEFERBAR" -> InStock.INSTOCK;
            case "0", "FALSE", "NON DISPONIBLE","OUT OF STOCK","OUT_OF_STOCK","OUTOFSTOCK", "HTTP://SCHEMA.ORG/OUTOFSTOCK", "HTTP://SCHEMA.ORG/PREORDER", "HTTP://SCHEMA.ORG/DISCONTINUED",
                 "HTTPS://SCHEMA.ORG/OUTOFSTOCK", "HTTPS://SCHEMA.ORG/PREORDER", "HTTPS://SCHEMA.ORG/DISCONTINUED",
                 "NON", "NO", "RUPTURE", "RUPTURE DE STOCK", "INDISPONIBLE", "PREORDER",
                 "NEIN", "NICHT AUF LAGER", "NICHT LAGERND", "NICHT VORRÄTIG", "NICHT VORRAETIG", "NICHT VERFÜGBAR",
                 "NICHT VERFUEGBAR", "NICHT LIEFERBAR", "NICHT MEHR LIEFERBAR", "NICHT MEHR VERFÜGBAR",
                 "NICHT MEHR VERFUEGBAR", "DERZEIT NICHT LIEFERBAR", "DERZEIT NICHT VERFÜGBAR",
                 "DERZEIT NICHT VERFUEGBAR", "MOMENTAN NICHT LIEFERBAR", "MOMENTAN NICHT VERFÜGBAR",
                 "MOMENTAN NICHT VERFUEGBAR", "AUSVERKAUFT", "VERGRIFFEN", "VORBESTELLUNG", "VORBESTELLBAR" ->
                    InStock.OUTOFSTOCK;
            // On back order, the item can still be ordered: its offer is kept, but it is not in stock (GOU-4896)
            case "UNKNOWN", "BACKORDER", "ONBACKORDER", "HTTP://SCHEMA.ORG/BACKORDER", "HTTPS://SCHEMA.ORG/BACKORDER",
                 "HTTP://SCHEMA.ORG/ONBACKORDER", "HTTPS://SCHEMA.ORG/ONBACKORDER" -> InStock.UNKNOWN;
            default -> {
                logger.error("Unknown InStock value : " + val);
            	throw new InvalidParameterException("Cannot parse inStock value : " + val);
            }
        };

	}
}
