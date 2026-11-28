package org.open4goods.agentrunner.adapter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

/**
 * Writes a shell script standing in for a provider CLI.
 */
final class FakeCli {

    private FakeCli() {
    }

    /**
     * @param dir directory of the script
     * @param name script name
     * @param body shell commands
     * @return the executable script path
     */
    static Path script(Path dir, String name, String body) throws IOException {
        Path file = dir.resolve(name);
        Files.writeString(file, "#!/bin/sh\n" + body + "\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
        return file;
    }
}
