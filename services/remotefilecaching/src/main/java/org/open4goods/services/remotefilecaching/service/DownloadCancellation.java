package org.open4goods.services.remotefilecaching.service;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashSet;
import java.util.Set;

import org.apache.commons.io.FileUtils;

/**
 * Lets another thread stop a download of {@link RemoteFileCachingService} and delete its work files at once (GOU-5247).
 * A download blocked on a silent server cannot be interrupted before its read timeout: {@link #cancel()} deletes the
 * files without waiting for it, and the download never creates them again.
 */
public final class DownloadCancellation {

	private static final int BUFFER_SIZE = 64 * 1024;

	/** Work files of the download, deleted by {@link #cancel()}. */
	private final Set<File> files = new LinkedHashSet<>();

	private boolean cancelled;

	/**
	 * Stops the download and deletes its work files. Never waits for the downloading thread. Does nothing on the files
	 * already handed over.
	 */
	public synchronized void cancel() {
		cancelled = true;
		files.forEach(FileUtils::deleteQuietly);
		files.clear();
	}

	/**
	 * Gives the work files to the caller, who deletes them from now on.
	 *
	 * @return false when the download was cancelled: its files are deleted
	 */
	public synchronized boolean handOver() {
		files.clear();
		return !cancelled;
	}

	/**
	 * Adds an existing work file.
	 *
	 * @throws IOException when the download is cancelled; the file is deleted
	 */
	synchronized void track(File file) throws IOException {
		if (cancelled) {
			FileUtils.deleteQuietly(file);
			throw cancelledException();
		}
		files.add(file);
	}

	/** Deletes a work file that is no longer needed. */
	synchronized void delete(File file) {
		FileUtils.deleteQuietly(file);
		files.remove(file);
	}

	/**
	 * Writes a stream to an existing work file, never created again once deleted.
	 *
	 * @throws IOException when the copy fails or the download is cancelled
	 */
	void copy(InputStream in, File file) throws IOException {
		try (OutputStream out = Files.newOutputStream(file.toPath(), StandardOpenOption.WRITE,
				StandardOpenOption.TRUNCATE_EXISTING)) {
			byte[] buffer = new byte[BUFFER_SIZE];
			int length;
			while ((length = in.read(buffer)) != -1) {
				check();
				out.write(buffer, 0, length);
			}
		}
	}

	/**
	 * @throws IOException when the download is cancelled
	 */
	synchronized void check() throws IOException {
		if (cancelled) {
			throw cancelledException();
		}
	}

	private static IOException cancelledException() {
		return new IOException("Download cancelled");
	}
}
