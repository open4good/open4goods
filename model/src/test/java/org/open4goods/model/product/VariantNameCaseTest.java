package org.open4goods.model.product;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The name of a model as a title writes it, not as the normalized title reads it (GOU-5760). */
class VariantNameCaseTest {

	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "NULL", value = {
			"Samsung Galaxy S25 128 Go Bleu nuit|GALAXY S25|Galaxy S25",
			"Smartphone Samsung Galaxy S25 5G 128Go|GALAXY S25 5G|Galaxy S25 5G",
			"Motorola moto g35 128 Go Vert|MOTO G35|moto g35",
			"Xiaomi Redmi Note 14 Pro+ 5G|NOTE 14 PRO+|Note 14 Pro+",
			"Écran Galaxy-S25 neuf|GALAXY S25|Galaxy-S25",
			"Téléphone Galaxy S25+ 256 Go|GALAXY S25|NULL",
			"Galaxy S250 256 Go|GALAXY S25|NULL",
			"SM-S931B 256 Go Noir|GALAXY S25|NULL" })
	void theNameIsReadInTheTitle(String title, String name, String written) {
		assertThat(VariantLines.asWritten(title, name)).isEqualTo(written);
	}
}
