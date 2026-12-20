package org.open4goods.api.services.imagetext;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import org.apache.commons.codec.digest.DigestUtils;
import org.open4goods.api.services.imagetext.ImageTextProperties.ModelFile;

/**
 * Local copies of the models (GOU-4567): each file is downloaded once and only used when its SHA-256 is the expected
 * one, so a file replaced at its source is never run.
 */
final class ModelFiles {

	private static final int TIMEOUT_MS = 30_000;

	private ModelFiles() {
	}

	/**
	 * @param folder folder of the models, created when missing
	 * @param name   local file name
	 * @param model  address and expected SHA-256
	 * @return the verified local file
	 * @throws IOException when the download fails or the content is not the expected one
	 */
	static Path get(Path folder, String name, ModelFile model) throws IOException {
		Path file = folder.resolve(name);
		if (Files.isRegularFile(file) && sha256(file).equals(model.getSha256())) {
			return file;
		}
		Files.createDirectories(folder);
		Path download = Files.createTempFile(folder, name, ".part");
		try {
			URLConnection connection = URI.create(model.getUrl()).toURL().openConnection();
			connection.setConnectTimeout(TIMEOUT_MS);
			connection.setReadTimeout(TIMEOUT_MS);
			try (InputStream in = connection.getInputStream()) {
				Files.copy(in, download, StandardCopyOption.REPLACE_EXISTING);
			}
			String actual = sha256(download);
			if (!actual.equals(model.getSha256())) {
				throw new IOException("Unexpected SHA-256 for " + model.getUrl() + ": " + actual);
			}
			Files.move(download, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			return file;
		} finally {
			Files.deleteIfExists(download);
		}
	}

	private static String sha256(Path file) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			return DigestUtils.sha256Hex(in);
		}
	}
}
