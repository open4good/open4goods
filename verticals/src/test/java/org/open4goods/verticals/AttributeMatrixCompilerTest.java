package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.matrix.AttributeMatrix;
import org.open4goods.model.vertical.matrix.MatrixAttribute;
import org.open4goods.model.vertical.matrix.MatrixSource;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.services.serialisation.service.SerialisationService;

/**
 * ADR 0024: the election order compiled from the {@code sources} of a matrix ({@code preferredSources}).
 */
class AttributeMatrixCompilerTest {

	private final AttributeMatrixCompiler compiler = new AttributeMatrixCompiler(Map.of("WEIGHT", weight()),
			new SerialisationService().getYamlMapper());

	/** A merchant listed before Icecat outranks it: the order does not fall back to eprel, icecat.biz. */
	@Test
	void aGovernedMatrixKeepsItsOrderWhenAGroupOfDatasourcesComesFirst() {
		assertThat(preferredSources(MatrixStatus.GOVERNED, "MERCHANT", "ICECAT"))
				.containsExactly(SourcableAttribute.OTHER_SOURCES, "icecat.biz");
		assertThat(preferredSources(MatrixStatus.GOVERNED, "ICECAT", "MERCHANT", "EPREL"))
				.containsExactly("icecat.biz", SourcableAttribute.OTHER_SOURCES, "eprel");
		assertThat(preferredSources(MatrixStatus.GOVERNED, "MERCHANT"))
				.containsExactly(SourcableAttribute.OTHER_SOURCES);
	}

	/** A legacy matrix compiles to the former preferredSources: ranked up to the first group, else the default. */
	@Test
	void aLegacyMatrixKeepsTheFormerOrder() {
		assertThat(preferredSources(MatrixStatus.LEGACY, "EPREL", "ICECAT", "ANY")).containsExactly("eprel",
				"icecat.biz");
		assertThat(preferredSources(MatrixStatus.LEGACY, "ICECAT", "MERCHANT", "EPREL", "ANY"))
				.containsExactly("icecat.biz");
		assertThat(preferredSources(MatrixStatus.LEGACY, "MERCHANT", "ICECAT", "ANY")).isNull();
	}

	private List<String> preferredSources(MatrixStatus status, String... sources) {
		MatrixAttribute attribute = new MatrixAttribute();
		attribute.setKey("WEIGHT");
		List<MatrixSource> matrixSources = new ArrayList<>();
		for (String sourceClass : sources) {
			MatrixSource source = new MatrixSource();
			source.setSource(sourceClass);
			matrixSources.add(source);
		}
		attribute.setSources(matrixSources);
		AttributeMatrix matrix = new AttributeMatrix();
		matrix.setVertical("laptop");
		matrix.setStatus(status);
		matrix.setAttributes(List.of(attribute));
		return compiler.compile(matrix, null).getAttributeConfigByKey("WEIGHT").getPreferredSources();
	}

	private static AttributeConfig weight() {
		AttributeConfig weight = new AttributeConfig();
		weight.setKey("WEIGHT");
		return weight;
	}
}
