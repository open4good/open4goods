package org.open4goods.services.feedservice.service;

import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.open4goods.commons.config.yml.datasource.XmlFeedProperties;

/**
 * Streams the products of an XML feed as CSV-like rows, so that the CSV column mapping of
 * {@link FeedIndexingWorker} applies unchanged.
 * <p>
 * Each element whose local name is one of {@link XmlFeedProperties#getItemElements()} (case-insensitive) is a
 * product, wherever it is in the document. Inside a product:
 * </p>
 * <ul>
 * <li>a text element gives a column named after its local name, without namespace prefix ({@code <g:gtin>} gives
 * {@code gtin});</li>
 * <li>a nested element joins the local names with {@code _} ({@code <price><amount>} gives {@code price_amount});</li>
 * <li>an attribute adds {@code _} and its local name to the element column ({@code <price currency="EUR">} gives
 * {@code price_currency}); an attribute of the product element itself gives a column named after it;</li>
 * <li>a repeated element keeps its first value under its name, the next ones under {@code name_2}, {@code name_3}...</li>
 * </ul>
 * <p>
 * <b>Security</b>: the JDK StAX parser is used with DTD support, external entities and external resolution
 * disabled. A document that declares a DTD or references an entity (other than the five predefined XML entities
 * and character references) is refused before any entity is resolved, so no local file is read and no network call
 * is made. The file size, the element depth, the value length and the number of columns are bounded by
 * {@link XmlFeedProperties}.
 * </p>
 * <p>
 * A malformed document stops the reading with an {@link XmlFeedException}: the products already returned are kept,
 * the following ones are lost. Not thread-safe; one instance per file.
 * </p>
 */
final class XmlFeedReader implements Closeable {

	/** Separator between the names of a nested element or attribute column. */
	static final String PATH_SEPARATOR = "_";

	private final XMLStreamReader reader;

	private final InputStream input;

	private final Set<String> itemElements;

	private final int maxDepth;

	private final int maxValueLength;

	private final int maxColumns;

	private Map<String, String> pending;

	private boolean finished;

	private int depth;

	/**
	 * Opens a reader on an XML stream.
	 *
	 * @param input XML bytes; the encoding is read from the XML declaration (UTF-8 by default)
	 * @param properties reading options and limits
	 * @throws XmlFeedException if the stream cannot be opened as XML
	 */
	XmlFeedReader(InputStream input, XmlFeedProperties properties) {
		XmlFeedProperties options = properties == null ? new XmlFeedProperties() : properties;
		this.input = new BoundedInputStream(input, options.getMaxFileSize());
		this.itemElements = options.getItemElements().stream()
				.map(name -> name.trim().toLowerCase(Locale.ROOT))
				.collect(Collectors.toSet());
		this.maxDepth = options.getMaxDepth();
		this.maxValueLength = options.getMaxValueLength();
		this.maxColumns = options.getMaxColumns();
		try {
			this.reader = secureFactory().createXMLStreamReader(this.input);
		} catch (XMLStreamException e) {
			throw new XmlFeedException("Unable to open the XML feed: " + e.getMessage(), e);
		}
	}

	/**
	 * Builds the JDK StAX factory with DTD, external entities and external resolution disabled. The JDK
	 * implementation is used whatever the classpath holds, so the settings below are always honoured.
	 *
	 * @return a factory safe against XXE and entity expansion
	 */
	static XMLInputFactory secureFactory() {
		XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false);
		factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
		factory.setProperty(XMLInputFactory.IS_COALESCING, false);
		factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
		factory.setXMLResolver((publicId, systemId, baseUri, namespace) -> {
			throw new XMLStreamException("External resources are not allowed in XML feeds");
		});
		return factory;
	}

	/**
	 * @return true if another product is available
	 * @throws XmlFeedException if the document is malformed, unsafe or exceeds a limit
	 */
	boolean hasNext() {
		if (pending == null && !finished) {
			pending = readNextItem();
		}
		return pending != null;
	}

	/**
	 * @return the columns of the next product, in document order
	 * @throws XmlFeedException if the document is malformed, unsafe or exceeds a limit
	 */
	Map<String, String> next() {
		if (!hasNext()) {
			throw new NoSuchElementException();
		}
		Map<String, String> item = pending;
		pending = null;
		return item;
	}

	private Map<String, String> readNextItem() {
		try {
			while (reader.hasNext()) {
				int event = reader.next();
				checkSafe(event);
				if (event == XMLStreamConstants.START_ELEMENT) {
					enterElement();
					if (itemElements.contains(reader.getLocalName().toLowerCase(Locale.ROOT))) {
						return readItem();
					}
				} else if (event == XMLStreamConstants.END_ELEMENT) {
					depth--;
				}
			}
			finished = true;
			return null;
		} catch (XMLStreamException e) {
			finished = true;
			throw new XmlFeedException("Invalid XML feed: " + e.getMessage(), e);
		} catch (XmlFeedException e) {
			finished = true;
			throw e;
		}
	}

	/**
	 * Reads the product whose start element is the current event, up to its end element.
	 */
	private Map<String, String> readItem() throws XMLStreamException {
		Map<String, String> item = new LinkedHashMap<>();
		Deque<String> path = new ArrayDeque<>();
		Deque<StringBuilder> texts = new ArrayDeque<>();
		addAttributes(item, null);
		int itemDepth = depth;
		while (reader.hasNext()) {
			int event = reader.next();
			checkSafe(event);
			switch (event) {
			case XMLStreamConstants.START_ELEMENT -> {
				enterElement();
				path.addLast(path.isEmpty() ? reader.getLocalName() : path.peekLast() + PATH_SEPARATOR + reader.getLocalName());
				texts.addLast(new StringBuilder());
				addAttributes(item, path.peekLast());
			}
			case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE -> {
				StringBuilder text = texts.peekLast();
				if (text != null && text.length() < maxValueLength) {
					String chunk = reader.getText();
					text.append(chunk, 0, Math.min(chunk.length(), maxValueLength - text.length()));
				}
			}
			case XMLStreamConstants.END_ELEMENT -> {
				depth--;
				if (depth < itemDepth) {
					return item;
				}
				String value = texts.removeLast().toString().trim();
				String column = path.removeLast();
				if (!value.isEmpty()) {
					put(item, column, value);
				}
			}
			default -> {
				// Comments and processing instructions carry no product data
			}
			}
		}
		throw new XmlFeedException("Unexpected end of the XML feed inside a product");
	}

	private void addAttributes(Map<String, String> item, String elementColumn) {
		for (int i = 0; i < reader.getAttributeCount(); i++) {
			String value = reader.getAttributeValue(i);
			if (value == null || value.isBlank()) {
				continue;
			}
			String name = reader.getAttributeLocalName(i);
			String column = elementColumn == null ? name : elementColumn + PATH_SEPARATOR + name;
			put(item, column, value.length() > maxValueLength ? value.substring(0, maxValueLength) : value.trim());
		}
	}

	/**
	 * Adds a column, under {@code name_2}, {@code name_3}... when the name is already taken. Columns beyond
	 * {@link XmlFeedProperties#getMaxColumns()} are dropped.
	 */
	private void put(Map<String, String> item, String column, String value) {
		if (item.size() >= maxColumns) {
			return;
		}
		String key = column;
		for (int index = 2; item.containsKey(key); index++) {
			key = column + PATH_SEPARATOR + index;
		}
		item.put(key, value);
	}

	private void enterElement() {
		depth++;
		if (depth > maxDepth) {
			throw new XmlFeedException("XML feed deeper than " + maxDepth + " elements");
		}
	}

	/**
	 * Refuses DTDs and entity references: with DTD support disabled the parser does not resolve them, they are
	 * rejected here so that a feed relying on them fails instead of being silently truncated.
	 */
	private static void checkSafe(int event) {
		if (event == XMLStreamConstants.DTD) {
			throw new XmlFeedException("DTD declarations are not allowed in XML feeds");
		}
		if (event == XMLStreamConstants.ENTITY_REFERENCE || event == XMLStreamConstants.ENTITY_DECLARATION) {
			throw new XmlFeedException("Entity references are not allowed in XML feeds");
		}
	}

	@Override
	public void close() throws IOException {
		try {
			reader.close();
		} catch (XMLStreamException e) {
			throw new IOException("Unable to close the XML feed reader", e);
		} finally {
			input.close();
		}
	}

	/**
	 * Raised when an XML feed cannot be read further: malformed or unsafe document, or exceeded limit.
	 */
	static final class XmlFeedException extends RuntimeException {

		private static final long serialVersionUID = 1L;

		XmlFeedException(String message) {
			super(message);
		}

		XmlFeedException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	/**
	 * Fails the reading once more than {@code maxBytes} bytes are read.
	 */
	private static final class BoundedInputStream extends FilterInputStream {

		private final long maxBytes;

		private long count;

		BoundedInputStream(InputStream in, long maxBytes) {
			super(in);
			this.maxBytes = maxBytes;
		}

		@Override
		public int read() throws IOException {
			int b = super.read();
			if (b >= 0) {
				count(1);
			}
			return b;
		}

		@Override
		public int read(byte[] b, int off, int len) throws IOException {
			int read = super.read(b, off, len);
			if (read > 0) {
				count(read);
			}
			return read;
		}

		@Override
		public long skip(long n) throws IOException {
			long skipped = super.skip(n);
			count(skipped);
			return skipped;
		}

		private void count(long bytes) {
			count += bytes;
			if (count > maxBytes) {
				throw new XmlFeedException("XML feed larger than " + maxBytes + " bytes");
			}
		}
	}
}
