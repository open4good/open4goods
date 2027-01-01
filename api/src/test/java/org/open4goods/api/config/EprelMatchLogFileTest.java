package org.open4goods.api.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.EprelMatchMetrics;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.slf4j.LoggerFactory;
import org.yaml.snakeyaml.Yaml;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;

/**
 * GOU-3418, GOU-3629, GOU-5954: eprel_match, brand equivalence and final "+" guard lines in eprel-match.log, at INFO despite the warn of
 * org.open4goods on beta and prod.
 */
class EprelMatchLogFileTest {

	@Test
	void batchLinesAreWrittenToTheDedicatedFile(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("eprel-match.log");
		Logger root = (Logger) LoggerFactory.getLogger("org.open4goods");
		Logger metricsLogger = (Logger) LoggerFactory.getLogger(EprelMatchMetrics.class);
		Level previousRoot = root.getLevel();
		Level previous = metricsLogger.getLevel();
		// beta and prod: org.open4goods at warn, the metrics logger at INFO (application.yml)
		root.setLevel(Level.WARN);
		metricsLogger.setLevel(Level.INFO);
		EprelMatchLogFile logFile = new EprelMatchLogFile(file.toString(), "", "");
		try {
			logFile.start();
			Product byGtin = product(1001L, 1001L);
			Product byModel = product(1002L, 9L);
			new EprelMatchMetrics(null).record("tv", List.of(byGtin, byModel, product(1003L, null)));
			logFile.stop();

			String content = Files.readString(file);
			assertTrue(content.contains("eprel_match vertical=tv eligible=3 matched=2 byGtin=1 byModel=1"), content);
		} finally {
			logFile.stop();
			root.setLevel(previousRoot);
			metricsLogger.setLevel(previous);
		}
	}

	/** GOU-3629: the brand equivalence logger inherits the INFO level and the file of the metrics logger. */
	@Test
	void brandEquivalenceLinesAreWrittenToTheDedicatedFile(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("eprel-match.log");
		Logger root = (Logger) LoggerFactory.getLogger("org.open4goods");
		Logger metricsLogger = (Logger) LoggerFactory.getLogger(EprelMatchMetrics.class);
		Logger brandLogger = (Logger) LoggerFactory.getLogger(EprelMatchMetrics.BRAND_EQUIVALENCE_LOGGER);
		Level previousRoot = root.getLevel();
		Level previous = metricsLogger.getLevel();
		root.setLevel(Level.WARN);
		metricsLogger.setLevel(Level.INFO);
		EprelMatchLogFile logFile = new EprelMatchLogFile(file.toString(), "", "");
		try {
			logFile.start();
			brandLogger.info("EPREL supplier {} of {} accepted for brand {} on an equal model, vertical {}", "AEG",
					"123456", "OEM", "dishwasher");
			logFile.stop();

			String content = Files.readString(file);
			assertTrue(content.contains("EPREL supplier AEG of 123456 accepted for brand OEM on an equal model, "
					+ "vertical dishwasher"), content);
		} finally {
			logFile.stop();
			root.setLevel(previousRoot);
			metricsLogger.setLevel(previous);
		}
	}

	/** GOU-5954: the logger of the final "+" guard inherits the INFO level and the file of the metrics logger. */
	@Test
	void plusSignLinesAreWrittenToTheDedicatedFile(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("eprel-match.log");
		Logger root = (Logger) LoggerFactory.getLogger("org.open4goods");
		Logger metricsLogger = (Logger) LoggerFactory.getLogger(EprelMatchMetrics.class);
		Logger plusSignLogger = (Logger) LoggerFactory.getLogger(EprelMatchMetrics.PLUS_SIGN_LOGGER);
		Level previousRoot = root.getLevel();
		Level previous = metricsLogger.getLevel();
		root.setLevel(Level.WARN);
		metricsLogger.setLevel(Level.INFO);
		EprelMatchLogFile logFile = new EprelMatchLogFile(file.toString(), "", "");
		try {
			logFile.start();
			plusSignLogger.info("EPREL {} ({}) not kept for {}: its labels read {}, {}, vertical {}", "2389229",
					"Tab A9", "product", "PLUS", "replaced by 2391869", "tablets");
			logFile.stop();

			String content = Files.readString(file);
			assertTrue(content.contains("EPREL 2389229 (Tab A9) not kept for product: its labels read PLUS, "
					+ "replaced by 2391869, vertical tablets"), content);
		} finally {
			logFile.stop();
			root.setLevel(previousRoot);
			metricsLogger.setLevel(previous);
		}
	}

	@Test
	@SuppressWarnings("unchecked")
	void applicationYmlKeepsTheMetricsLoggerAtInfo() throws Exception {
		try (InputStream in = getClass().getResourceAsStream("/application.yml")) {
			Map<String, Object> yml = new Yaml().load(in);
			Map<String, Object> levels = (Map<String, Object>) ((Map<String, Object>) yml.get("logging")).get("level");
			assertEquals("INFO", levels.get(EprelMatchMetrics.class.getName()));
		}
	}

	@Test
	void defaultFileSitsNextToTheOtherLogs() {
		assertEquals(Path.of("/x/eprel-match.log").toString(), new EprelMatchLogFile("", "/x", "").resolveFile());
	}

	private static Product product(long gtin, Long eprelGtin) {
		Product p = new Product(gtin);
		p.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "A");
		p.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "m" + gtin);
		p.setOffersCount(1);
		if (eprelGtin != null) {
			EprelProduct e = new EprelProduct();
			e.setNumericGtin(eprelGtin);
			p.setEprelDatas(e);
		}
		return p;
	}
}
