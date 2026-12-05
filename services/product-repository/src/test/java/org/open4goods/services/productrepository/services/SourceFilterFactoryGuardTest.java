package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * GOU-2960: Spring Data Elasticsearch sends {@code "_source": true} as soon as {@code fetchSource} is set, and then
 * drops the includes and the excludes, so the whole document is read. Every projection goes through
 * {@code SourceFilters.projection} of the {@code model} module, called by
 * {@link ProductRepository#customSourceFilter(String[], String[])} and by the EPREL service: this test scans the main
 * sources of every module and fails when a {@code FetchSourceFilter} with fields is built anywhere else.
 */
class SourceFilterFactoryGuardTest {

    /** {@code new FetchSourceFilter(<fetchSource>, <includes>, <excludes>)}, arguments possibly on several lines. */
    private static final Pattern CONSTRUCTOR = Pattern.compile(
            "new\\s+(?:[\\w.]+\\.)?FetchSourceFilter\\s*\\(\\s*([^,]+?)\\s*,\\s*([^,]+?)\\s*,", Pattern.DOTALL);

    /** The builder drops the fields the same way when {@code withFetchSource(true)} is called. */
    private static final Pattern BUILDER_FETCH_SOURCE = Pattern.compile("withFetchSource\\s*\\(\\s*(?:true|Boolean\\.TRUE)");

    private static final Path FACTORY = Path.of("model", "src", "main", "java", "org", "open4goods", "model", "util",
            "SourceFilters.java");

    @Test
    void projectionsAreBuiltByTheSharedFactoryOnly() throws IOException {
        Path root = repositoryRoot();
        List<String> violations = new ArrayList<>();
        int factoryProjections = 0;
        for (Path file : mainSources(root)) {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            Path relative = root.relativize(file);
            Matcher constructor = CONSTRUCTOR.matcher(source);
            while (constructor.find()) {
                boolean withFields = !"null".equals(constructor.group(2)) || !source
                        .substring(constructor.end()).stripLeading().startsWith("null");
                if (!withFields) {
                    continue;
                }
                if (relative.equals(FACTORY) && "null".equals(constructor.group(1))) {
                    factoryProjections++;
                } else {
                    violations.add(relative + ":" + line(source, constructor.start()));
                }
            }
            Matcher builder = BUILDER_FETCH_SOURCE.matcher(source);
            while (builder.find()) {
                violations.add(relative + ":" + line(source, builder.start()));
            }
        }

        assertThat(violations)
                .as("Build source projections with SourceFilters.projection or ProductRepository.customSourceFilter (GOU-2960)")
                .isEmpty();
        assertThat(factoryProjections).as("SourceFilters.projection builds every projection").isEqualTo(1);
    }

    private static List<Path> mainSources(Path root) throws IOException {
        List<Path> sources = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
                boolean skipped = !dir.equals(root) && (name.startsWith(".") || name.equals("target")
                        || name.equals("node_modules") || name.equals("frontend"));
                return skipped ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                String relative = root.relativize(file).toString().replace('\\', '/');
                if (relative.endsWith(".java") && relative.contains("/src/main/java/")) {
                    sources.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return sources;
    }

    /** Root of the Maven reactor, found from the module directory surefire runs in. */
    private static Path repositoryRoot() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("pom.xml")) && Files.isRegularFile(dir.resolve(FACTORY))) {
                return dir;
            }
        }
        throw new IllegalStateException("Repository root not found from " + Path.of("").toAbsolutePath());
    }

    private static long line(String source, int offset) {
        return source.substring(0, offset).chars().filter(c -> c == '\n').count() + 1;
    }
}
