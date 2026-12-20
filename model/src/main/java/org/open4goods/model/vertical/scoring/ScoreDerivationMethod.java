package org.open4goods.model.vertical.scoring;

/**
 * How a derived score ({@code AttributeConfig.scoreSources}) combines its source attributes.
 */
public enum ScoreDerivationMethod {

    /**
     * The raw value of the first source holding a parseable value, never an average (GOU-2041).
     */
    FIRST_AVAILABLE,

    /**
     * A value per square decimetre of screen (GOU-1884): the first source divided by the screen area computed from
     * the second source, a diagonal in inches, and the configured aspect ratio. Both sources are required.
     */
    SCREEN_AREA_DENSITY,

    /**
     * The cycle energy of an oven on the electric reference of its volume (GOU-4622): the sources are the consumption
     * (kWh), the cavity volume (litres) and the energy type. An electric oven keeps its consumption; a gas one gets
     * {@code EC x SEC_electric(V) / SEC_gas(V)} of Regulation (EU) No 65/2014 ({@code OvenCavityEnergy}). Another or
     * a missing energy type gives no value.
     */
    OVEN_ELECTRIC_EQUIVALENT
}
