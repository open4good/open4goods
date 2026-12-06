package org.open4goods.brand.model;

/**
 * Open-data source of a {@link ProductRecall}.
 */
public enum RecallSource {

    /** French product recalls, rappel.conso.gouv.fr (Licence Ouverte 2.0). */
    RAPPELCONSO,

    /** EU rapid alert system for dangerous non-food products. */
    SAFETY_GATE
}
