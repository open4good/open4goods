package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.commons.config.yml.datasource.XmlFeedProperties;

import com.sun.net.httpserver.HttpServer;

/**
 * Reads XML product feeds as rows (GOU-2901), and refuses unsafe documents (XXE, entity expansion).
 */
class XmlFeedReaderTest {

	@TempDir
	Path tempDir;

	@Test
	void readsTheProductsOfTheKwankoSampleAsRows() throws Exception {
		List<Map<String, String>> rows;
		try (InputStream input = getClass().getResourceAsStream("/kwanko/boulanger-sample.xml")) {
			rows = readAll(input, new XmlFeedProperties());
		}

		assertThat(rows).hasSize(3);
		assertThat(rows.getFirst())
				.containsEntry("id", "1000001")
				.containsEntry("name", "Téléviseur LED 127 cm 4K tracké")
				.containsEntry("url", "https://action.metaffiliation.com/trk.php?mclic=P0000000B00F00DS1UF0000a0b000000001V4")
				.containsEntry("price", "399.99")
				.containsEntry("price_currency", "EUR")
				.containsEntry("ean", "5901292521486")
				.containsEntry("category", "TV & Home cinéma > Téléviseur")
				.containsEntry("description", "<p>Ligne avec lien tracké Kwanko</p>")
				.doesNotContainKey("lang");
		assertThat(rows).extracting(row -> row.get("ean")).containsExactly("5901292521486", "3701763602391", "8806099028282");
	}

	@Test
	void namesNamespacedNestedAndRepeatedElementsByLocalPath() throws Exception {
		String xml = """
				<?xml version="1.0"?>
				<rss xmlns:g="http://base.google.com/ns/1.0" version="2.0">
				  <channel>
				    <title>Catalogue</title>
				    <item>
				      <g:id>A1</g:id>
				      <title>Lampe</title>
				      <g:gtin>3700000000017</g:gtin>
				      <g:image_link>https://img.example/a.jpg</g:image_link>
				      <g:additional_image_link>https://img.example/b.jpg</g:additional_image_link>
				      <g:additional_image_link>https://img.example/c.jpg</g:additional_image_link>
				      <g:shipping><g:country>FR</g:country><g:price>4.90 EUR</g:price></g:shipping>
				      <empty/>
				      <!-- comment -->
				    </item>
				    <ITEM><title>Second &#233;l&#233;ment</title></ITEM>
				  </channel>
				</rss>
				""";

		List<Map<String, String>> rows = readAll(xml, new XmlFeedProperties());

		assertThat(rows).hasSize(2);
		assertThat(rows.getFirst())
				.containsEntry("id", "A1")
				.containsEntry("title", "Lampe")
				.containsEntry("gtin", "3700000000017")
				.containsEntry("image_link", "https://img.example/a.jpg")
				.containsEntry("additional_image_link", "https://img.example/b.jpg")
				.containsEntry("additional_image_link_2", "https://img.example/c.jpg")
				.containsEntry("shipping_country", "FR")
				.containsEntry("shipping_price", "4.90 EUR")
				.doesNotContainKeys("empty", "shipping");
		assertThat(rows.get(1)).containsExactly(Map.entry("title", "Second élément"));
	}

	@Test
	void productElementNamesComeFromTheConfiguration() throws Exception {
		XmlFeedProperties properties = new XmlFeedProperties();
		properties.setItemElements(new java.util.LinkedHashSet<>(List.of("article")));

		List<Map<String, String>> rows = readAll("<root><article><ean>1</ean></article><product><ean>2</ean></product></root>", properties);

		assertThat(rows).extracting(row -> row.get("ean")).containsExactly("1");
	}

	@Test
	void externalFileEntityIsRefusedWithoutReadingTheFile() throws Exception {
		Path secret = Files.writeString(tempDir.resolve("secret.txt"), "TOP-SECRET-CONTENT");
		String xml = """
				<?xml version="1.0"?>
				<!DOCTYPE catalogue [<!ENTITY xxe SYSTEM "%s">]>
				<catalogue><product><name>&xxe;</name></product></catalogue>
				""".formatted(secret.toUri());

		List<Map<String, String>> rows = new ArrayList<>();
		assertThatThrownBy(() -> readInto(xml, rows))
				.isInstanceOf(XmlFeedReader.XmlFeedException.class)
				.hasMessageContaining("DTD")
				.hasMessageNotContaining("TOP-SECRET-CONTENT");
		assertThat(rows).isEmpty();
	}

	@Test
	void externalNetworkEntityAndDtdAreRefusedWithoutAnyCall() throws Exception {
		AtomicInteger calls = new AtomicInteger();
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			calls.incrementAndGet();
			byte[] body = "<!ENTITY leak \"leaked\">".getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		try {
			String base = "http://127.0.0.1:" + server.getAddress().getPort();
			String entity = """
					<?xml version="1.0"?>
					<!DOCTYPE catalogue [<!ENTITY xxe SYSTEM "%s/entity">]>
					<catalogue><product><name>&xxe;</name></product></catalogue>
					""".formatted(base);
			String externalDtd = """
					<?xml version="1.0"?>
					<!DOCTYPE catalogue SYSTEM "%s/catalogue.dtd">
					<catalogue><product><name>&leak;</name></product></catalogue>
					""".formatted(base);
			String parameterEntity = """
					<?xml version="1.0"?>
					<!DOCTYPE catalogue [<!ENTITY %% remote SYSTEM "%s/remote.dtd"> %%remote;]>
					<catalogue><product><name>x</name></product></catalogue>
					""".formatted(base);

			for (String xml : List.of(entity, externalDtd, parameterEntity)) {
				assertThatThrownBy(() -> readAll(xml, new XmlFeedProperties())).isInstanceOf(XmlFeedReader.XmlFeedException.class);
			}
			assertThat(calls).hasValue(0);
		} finally {
			server.stop(0);
		}
	}

	@Test
	void entityExpansionIsRefused() {
		String billionLaughs = """
				<?xml version="1.0"?>
				<!DOCTYPE lolz [<!ENTITY lol "lol"><!ENTITY lol2 "&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;">]>
				<catalogue><product><name>&lol2;</name></product></catalogue>
				""";

		assertThatThrownBy(() -> readAll(billionLaughs, new XmlFeedProperties())).isInstanceOf(XmlFeedReader.XmlFeedException.class);
	}

	@Test
	void undeclaredEntityIsRefused() {
		assertThatThrownBy(() -> readAll("<catalogue><product><name>&nbsp;</name></product></catalogue>", new XmlFeedProperties()))
				.isInstanceOf(XmlFeedReader.XmlFeedException.class);
	}

	@Test
	void depthIsBounded() {
		XmlFeedProperties properties = new XmlFeedProperties();
		properties.setMaxDepth(4);

		assertThatThrownBy(() -> readAll("<a><product><b><c><d>x</d></c></b></product></a>", properties))
				.isInstanceOf(XmlFeedReader.XmlFeedException.class)
				.hasMessageContaining("deeper than 4");
	}

	@Test
	void sizeIsBoundedAndProductsReadBeforeTheLimitAreKept() {
		XmlFeedProperties properties = new XmlFeedProperties();
		properties.setMaxFileSize(10_000);
		StringBuilder xml = new StringBuilder("<catalogue>");
		for (int i = 0; i < 1_000; i++) {
			xml.append("<product><ean>").append(i).append("</ean></product>");
		}
		xml.append("</catalogue>");

		List<Map<String, String>> rows = new ArrayList<>();
		assertThatThrownBy(() -> readInto(xml.toString(), rows, properties))
				.isInstanceOf(XmlFeedReader.XmlFeedException.class)
				.hasMessageContaining("larger than 10000 bytes");
		assertThat(rows).isNotEmpty().hasSizeLessThan(1_000);
	}

	@Test
	void valuesAndColumnsAreBounded() throws Exception {
		XmlFeedProperties properties = new XmlFeedProperties();
		properties.setMaxValueLength(5);
		properties.setMaxColumns(2);

		List<Map<String, String>> rows = readAll(
				"<catalogue><product><name>abcdefghij</name><ean>123</ean><brand>X</brand></product></catalogue>", properties);

		assertThat(rows).containsExactly(Map.of("name", "abcde", "ean", "123"));
	}

	@Test
	void malformedDocumentStopsTheReadingOnce() {
		XmlFeedReader reader = new XmlFeedReader(stream("<catalogue><product><ean>1</ean></product><product><ean>2</product>"),
				new XmlFeedProperties());

		assertThat(reader.next()).containsEntry("ean", "1");
		assertThatThrownBy(reader::hasNext).isInstanceOf(XmlFeedReader.XmlFeedException.class);
		assertThat(reader.hasNext()).isFalse();
	}

	private List<Map<String, String>> readAll(String xml, XmlFeedProperties properties) throws Exception {
		List<Map<String, String>> rows = new ArrayList<>();
		readInto(xml, rows, properties);
		return rows;
	}

	private List<Map<String, String>> readAll(InputStream input, XmlFeedProperties properties) throws Exception {
		List<Map<String, String>> rows = new ArrayList<>();
		try (XmlFeedReader reader = new XmlFeedReader(input, properties)) {
			while (reader.hasNext()) {
				rows.add(reader.next());
			}
		}
		return rows;
	}

	private void readInto(String xml, List<Map<String, String>> rows) throws Exception {
		readInto(xml, rows, new XmlFeedProperties());
	}

	private void readInto(String xml, List<Map<String, String>> rows, XmlFeedProperties properties) throws Exception {
		try (XmlFeedReader reader = new XmlFeedReader(stream(xml), properties)) {
			while (reader.hasNext()) {
				rows.add(reader.next());
			}
		}
	}

	private static InputStream stream(String xml) {
		return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
	}
}
