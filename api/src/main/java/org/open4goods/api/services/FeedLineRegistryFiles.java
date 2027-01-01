package org.open4goods.api.services;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.CRC32C;

/**
 * Files of the feed line registry (GOU-5704, ADR 0030), outside the Java heap: fixed-size records of 24 bytes (GTIN,
 * fingerprint, {@link FeedLineStamp}), read and written through small buffers.
 *
 * <p>Every file starts with a header of {@link #HEADER} bytes: magic, version, two longs, group and datasource
 * name, then two more longs at its end. The state of a group ({@code .reg}) holds its records sorted by GTIN then
 * fingerprint, then the CRC32C of the records; the observations of a run ({@code .obs}) hold the records of its reads in
 * the order of their lines, appended; the GTINs a merge no longer follows ({@code .absent}, GOU-5708) hold one record
 * per GTIN.
 */
final class FeedLineRegistryFiles {

	/** Size of the header of each file. */
	static final int HEADER = 512;

	/** Size of a record: GTIN, fingerprint, {@link FeedLineStamp}. */
	static final int RECORD = 24;

	/** Version of the format: a file of another version is not read. */
	static final int VERSION = 1;

	/**
	 * Version written in mode {@code on} (GOU-5707), whose entries tell the confirmed writes. Neither mode reads the files
	 * of the other: nothing proves the writes of a state of {@code measure}, nor those of a state of {@code on} left aside.
	 */
	static final int CONFIRMED_VERSION = 2;

	/** Magic of the state of a group. */
	static final int STATE_MAGIC = 0x4f344752;

	/** Magic of the observations of a run. */
	static final int OBSERVATIONS_MAGIC = 0x4f34474f;

	/** Magic of the GTINs a merge no longer follows. */
	static final int ABSENT_MAGIC = 0x4f344741;

	/** Position of the two last longs of a header, after the longest names. */
	private static final int TAIL = HEADER - 2 * Long.BYTES;

	/** Longest group or datasource name written in a header, in UTF-8 bytes. */
	private static final int MAX_NAME = 230;

	private static final int BUFFER_RECORDS = 4096;

	private FeedLineRegistryFiles() {
	}

	/**
	 * Name of the files of a group: its readable characters and the start of the SHA-256 of its name, so that two
	 * groups never share files.
	 */
	static String safeName(String group) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(group.getBytes(StandardCharsets.UTF_8));
			String readable = group.replaceAll("[^A-Za-z0-9.-]", "_");
			return (readable.length() > 80 ? readable.substring(0, 80) : readable) + "-"
					+ HexFormat.of().formatHex(digest, 0, 4);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 missing", e);
		}
	}

	/**
	 * Header of a file.
	 *
	 * @param magic          {@link #STATE_MAGIC} or {@link #OBSERVATIONS_MAGIC}
	 * @param version        version of the format
	 * @param first          state: date of the commit; observations: id of the run; absent GTINs: date before which
	 *                       their offers were seen
	 * @param second         state: number of records; observations: 1 for a run of a pass, 0 outside a pass
	 * @param group          datasource configuration
	 * @param datasourceName name of the datasource
	 * @param third          state in mode {@code on}: start of the last complete pass merged into it, 0 when none; else 0
	 * @param fourth         state in mode {@code on}: oldest date seen among its records; else 0
	 */
	record Header(int magic, int version, long first, long second, String group, String datasourceName, long third,
			long fourth) {

		Header(int magic, int version, long first, long second, String group, String datasourceName) {
			this(magic, version, first, second, group, datasourceName, 0, 0);
		}

		ByteBuffer bytes() {
			ByteBuffer buffer = ByteBuffer.allocate(HEADER);
			buffer.putInt(magic).putInt(version).putLong(first).putLong(second);
			putName(buffer, group);
			putName(buffer, datasourceName);
			buffer.putLong(TAIL, third).putLong(TAIL + Long.BYTES, fourth);
			buffer.position(0);
			return buffer;
		}

		private static void putName(ByteBuffer buffer, String name) {
			byte[] bytes = (name == null ? "" : name).getBytes(StandardCharsets.UTF_8);
			int length = Math.min(bytes.length, MAX_NAME);
			buffer.putShort((short) length).put(bytes, 0, length);
		}

		/** @return the header, {@code null} when the file is shorter than a header */
		static Header read(FileChannel channel) throws IOException {
			ByteBuffer buffer = ByteBuffer.allocate(HEADER);
			while (buffer.hasRemaining()) {
				if (channel.read(buffer, buffer.position()) < 0) {
					return null;
				}
			}
			buffer.flip();
			int magic = buffer.getInt();
			int version = buffer.getInt();
			long first = buffer.getLong();
			long second = buffer.getLong();
			String group = name(buffer);
			String datasourceName = group == null ? null : name(buffer);
			return group == null || datasourceName == null ? null : new Header(magic, version, first, second, group,
					datasourceName, buffer.getLong(TAIL), buffer.getLong(TAIL + Long.BYTES));
		}

		private static String name(ByteBuffer buffer) {
			int length = buffer.getShort();
			if (length < 0 || length > MAX_NAME || length > buffer.remaining()) {
				return null;
			}
			byte[] bytes = new byte[length];
			buffer.get(bytes);
			return new String(bytes, StandardCharsets.UTF_8);
		}

		/** Whether a name stored in a header stands for this one, cut like it at {@link #MAX_NAME} bytes. */
		static boolean sameName(String stored, String name) {
			byte[] bytes = name.getBytes(StandardCharsets.UTF_8);
			return stored.equals(bytes.length <= MAX_NAME ? name : new String(bytes, 0, MAX_NAME, StandardCharsets.UTF_8));
		}
	}

	/**
	 * Checks the state of a group before it is read.
	 *
	 * @param version version expected
	 * @return {@code null} when the file is a valid state of the group, else why it is not read
	 */
	static String invalidState(Path file, String group, int version) {
		if (!Files.isRegularFile(file)) {
			return "missing";
		}
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
			Header header = Header.read(channel);
			if (header == null || header.magic() != STATE_MAGIC) {
				return "unreadable";
			}
			if (header.version() != version) {
				return "version " + header.version();
			}
			if (!Header.sameName(header.group(), group)) {
				return "other group";
			}
			if (channel.size() != HEADER + header.second() * RECORD + Long.BYTES) {
				return "truncated";
			}
			CRC32C crc = new CRC32C();
			ByteBuffer buffer = ByteBuffer.allocate(RECORD * BUFFER_RECORDS);
			long position = HEADER;
			long end = channel.size() - Long.BYTES;
			while (position < end) {
				buffer.clear().limit((int) Math.min(buffer.capacity(), end - position));
				int read = channel.read(buffer, position);
				if (read < 0) {
					return "truncated";
				}
				buffer.flip();
				crc.update(buffer);
				position += read;
			}
			ByteBuffer stored = ByteBuffer.allocate(Long.BYTES);
			channel.read(stored, end);
			return stored.flip().getLong() == crc.getValue() ? null : "checksum";
		} catch (IOException e) {
			return "unreadable: " + e.getMessage();
		}
	}

	/**
	 * Header of the state of a group, {@code null} when the file is missing or of another format. Not checked: see
	 * {@link #invalidState}.
	 */
	static Header stateHeader(Path file, int version) {
		return header(file, STATE_MAGIC, version);
	}

	/** Header of a file, {@code null} when it is missing, of another kind or of another version. */
	static Header header(Path file, int magic, int version) {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
			Header header = Header.read(channel);
			return header != null && header.magic() == magic && header.version() == version ? header : null;
		} catch (IOException e) {
			return null;
		}
	}

	/** Sequential reader of the records of a file, from a position to the end of its records. */
	static final class RecordReader implements Closeable {

		private final FileChannel channel;

		private final ByteBuffer buffer = ByteBuffer.allocate(RECORD * BUFFER_RECORDS);

		private long position;

		private final long end;

		/** Current record, valid after {@link #next()} returned true. */
		long gtin;

		long fingerprint;

		long stamp;

		/**
		 * @param file     the file
		 * @param position first byte of the records
		 * @param trailer  bytes after the records (the CRC of a state)
		 */
		RecordReader(Path file, long position, int trailer) throws IOException {
			this.channel = FileChannel.open(file, StandardOpenOption.READ);
			this.position = position;
			long records = Math.max(0, (channel.size() - trailer - position) / RECORD);
			this.end = position + records * RECORD;
			buffer.limit(0);
		}

		/** @return a reader of the records of a state, checked first by {@link #invalidState} */
		static RecordReader state(Path file) throws IOException {
			return new RecordReader(file, HEADER, Long.BYTES);
		}

		boolean next() throws IOException {
			if (buffer.remaining() < RECORD) {
				if (position >= end) {
					return false;
				}
				buffer.clear().limit((int) Math.min(buffer.capacity(), end - position));
				while (buffer.hasRemaining()) {
					int read = channel.read(buffer, position);
					if (read < 0) {
						throw new IOException("File shorter than read at its start");
					}
					position += read;
				}
				buffer.flip();
			}
			gtin = buffer.getLong();
			fingerprint = buffer.getLong();
			stamp = buffer.getLong();
			return true;
		}

		@Override
		public void close() throws IOException {
			channel.close();
		}
	}

	/** Buffered writer of records after a header, with the CRC of what it wrote. */
	static final class RecordWriter implements Closeable {

		private final FileChannel channel;

		private final ByteBuffer buffer = ByteBuffer.allocate(RECORD * BUFFER_RECORDS);

		private final CRC32C crc = new CRC32C();

		private long records;

		/** Creates the file, its header first. */
		RecordWriter(Path file, Header header) throws IOException {
			this.channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
					StandardOpenOption.WRITE);
			writeFully(channel, header.bytes(), 0);
		}

		void write(long gtin, long fingerprint, long stamp) throws IOException {
			if (!buffer.hasRemaining()) {
				flush();
			}
			buffer.putLong(gtin).putLong(fingerprint).putLong(stamp);
			records++;
		}

		long records() {
			return records;
		}

		private void flush() throws IOException {
			buffer.flip();
			crc.update(buffer.duplicate());
			writeFully(channel, buffer, channel.size());
			buffer.clear();
		}

		/**
		 * Ends a state: CRC after the records, final header, then the file on disk.
		 *
		 * @param header header with the number of records
		 */
		void finishState(Header header) throws IOException {
			flush();
			ByteBuffer trailer = ByteBuffer.allocate(Long.BYTES).putLong(crc.getValue()).flip();
			writeFully(channel, trailer, channel.size());
			writeFully(channel, header.bytes(), 0);
			channel.force(true);
		}

		/** Ends a file of records without trailer. */
		void finish() throws IOException {
			flush();
		}

		@Override
		public void close() throws IOException {
			channel.close();
		}
	}

	static void writeFully(FileChannel channel, ByteBuffer buffer, long position) throws IOException {
		long at = position;
		while (buffer.hasRemaining()) {
			at += channel.write(buffer, at);
		}
	}
}
