package org.open4goods.model.eprel;

import java.util.Map;

/**
 * Energy of an oven cavity under Commission Delegated Regulation (EU) No 65/2014 (GOU-4622).
 *
 * <p>The regulation computes the energy efficiency index of a cavity as {@code EEI = EC / SEC x 100}, where EC is the
 * energy of a standard cycle and SEC the standard energy consumption of a cavity of volume V (litres):
 * {@code 0.0042 V + 0.55} kWh for an electric cavity, {@code 0.044 V + 3.53} MJ for a gas cavity.
 *
 * <p>EPREL declares the cycle energy of a cavity in two modes, conventional and fan-forced. The kept consumption is
 * the lower one, on which the EEI is computed, provided it agrees with the declared EEI: on the ovens of 2026-12-19
 * the lower mode is the closer to {@code EEI x SEC / 100} for 1,595 of the 1,623 cavities with two different modes.
 */
public final class OvenCavityEnergy {

	/** Heat source of an electric cavity, as EPREL {@code heatSourceType} and {@code OVEN_ENERGY_TYPE} write it. */
	public static final String ELECTRIC = "ELECTRIC";

	/** Heat source of a gas cavity, as EPREL {@code heatSourceType} and {@code OVEN_ENERGY_TYPE} write it. */
	public static final String GAS = "GAS";

	/**
	 * Largest relative gap between the kept consumption and {@code EEI x SEC / 100}. On the 2,002 rated ovens of
	 * 2026-12-19: 0.32 % median, 1.5 % at the 95th percentile, none between 12.4 % and 28.6 % (GOU-4622).
	 */
	public static final double CONSISTENCY_TOLERANCE = 0.15;

	private static final double MJ_PER_KWH = 3.6;

	private OvenCavityEnergy() {
	}

	/**
	 * The standard energy consumption SEC of a cavity, in kWh.
	 *
	 * @param heatSource   {@link #ELECTRIC} or {@link #GAS}
	 * @param volumeLitres the cavity volume, in litres
	 * @return the SEC in kWh, {@code null} for another heat source or a volume that is not positive
	 */
	public static Double referenceKwh(String heatSource, double volumeLitres) {
		if (!(volumeLitres > 0.0)) {
			return null;
		}
		if (ELECTRIC.equals(heatSource)) {
			return 0.0042 * volumeLitres + 0.55;
		}
		if (GAS.equals(heatSource)) {
			return (0.044 * volumeLitres + 3.53) / MJ_PER_KWH;
		}
		return null;
	}

	/**
	 * The cycle energy of a cavity expressed on the electric reference of its volume, {@code EC x SEC_electric / SEC}:
	 * the energy an electric cavity of the same volume and the same EEI would use. An electric cavity keeps its EC.
	 *
	 * @param kwh          the cycle energy, in kWh
	 * @param heatSource   {@link #ELECTRIC} or {@link #GAS}
	 * @param volumeLitres the cavity volume, in litres
	 * @return the electric equivalent in kWh, {@code null} when a reference cannot be computed
	 */
	public static Double electricEquivalentKwh(double kwh, String heatSource, double volumeLitres) {
		Double reference = referenceKwh(heatSource, volumeLitres);
		Double electric = referenceKwh(ELECTRIC, volumeLitres);
		if (reference == null || electric == null) {
			return null;
		}
		return kwh * electric / reference;
	}

	/**
	 * The consumption kept from an EPREL cavity: the lower of {@code energyConsumptionCycle} and
	 * {@code energyConsumptionCycleFanForced} (kWh), when it is within {@link #CONSISTENCY_TOLERANCE} of
	 * {@code energyEfficiencyIndex x SEC / 100}. An inconsistent value is not replaced by the other mode.
	 *
	 * @param cavity an element of the EPREL {@code cavities} list
	 * @return the consumption in kWh, {@code null} when the cavity declares no consumption, no EEI, no volume or no
	 *         known heat source, or when the lower consumption disagrees with its EEI
	 */
	public static Double keptConsumptionKwh(Map<?, ?> cavity) {
		Double conventional = positive(cavity.get("energyConsumptionCycle"));
		Double fanForced = positive(cavity.get("energyConsumptionCycleFanForced"));
		Double eei = positive(cavity.get("energyEfficiencyIndex"));
		Double volume = positive(cavity.get("volume"));
		if ((conventional == null && fanForced == null) || eei == null || volume == null) {
			return null;
		}
		Double reference = referenceKwh(String.valueOf(cavity.get("heatSourceType")), volume);
		if (reference == null) {
			return null;
		}
		double kept = conventional == null ? fanForced : fanForced == null ? conventional : Math.min(conventional, fanForced);
		double expected = eei * reference / 100.0;
		return Math.abs(kept - expected) <= CONSISTENCY_TOLERANCE * expected ? kept : null;
	}

	private static Double positive(Object value) {
		if (value == null) {
			return null;
		}
		try {
			double number = value instanceof Number n ? n.doubleValue() : Double.parseDouble(value.toString().trim());
			return Double.isFinite(number) && number > 0.0 ? number : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
