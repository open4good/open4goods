package org.open4goods.agentrunner.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.open4goods.agentrunner.adapter.AgentAdapter.ProcessOutput;
import org.springframework.stereotype.Component;

/**
 * Starts a CLI with an empty environment (only {@code PATH}, {@code HOME} and the given variables),
 * in a given working directory, and kills it with its descendants at the wall-clock timeout.
 */
@Component
public class ProcessExecutor {

    private static final String SAFE_PATH = "/usr/local/bin:/usr/bin:/bin";

    /**
     * Result of an execution.
     *
     * @param output captured output
     * @param timedOut true when the process was killed by the timeout
     */
    public record Execution(ProcessOutput output, boolean timedOut) {
    }

    /**
     * Runs a process and waits for its end or its timeout.
     *
     * @param command executable and arguments
     * @param env variables added to the minimal environment
     * @param stdin text written on standard input
     * @param home HOME of the process
     * @param workDir working directory
     * @param timeout wall-clock timeout
     * @param maxOutputBytes cap of each captured stream
     * @return the execution result
     * @throws IOException when the process cannot start
     * @throws InterruptedException when interrupted while waiting
     */
    public Execution execute(List<String> command, Map<String, String> env, String stdin, Path home,
            Path workDir, Duration timeout, int maxOutputBytes) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command).directory(workDir.toFile());
        Map<String, String> environment = builder.environment();
        environment.clear();
        environment.put("PATH", SAFE_PATH);
        environment.put("HOME", home.toString());
        environment.put("LANG", "C.UTF-8");
        environment.putAll(env);

        Process process = builder.start();
        CompletableFuture<String> out = CompletableFuture.supplyAsync(() -> read(process.getInputStream(), maxOutputBytes),
                Thread::startVirtualThread);
        CompletableFuture<String> err = CompletableFuture.supplyAsync(() -> read(process.getErrorStream(), maxOutputBytes),
                Thread::startVirtualThread);
        try (var stdinStream = process.getOutputStream()) {
            stdinStream.write(stdin.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // the CLI may exit before reading its whole input: its exit code tells
        }
        boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (!finished) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            process.waitFor(10, TimeUnit.SECONDS);
        }
        String stdout = out.join();
        String stderr = err.join();
        return new Execution(new ProcessOutput(finished ? process.exitValue() : -1, stdout, stderr), !finished);
    }

    private static String read(InputStream stream, int max) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        try (stream) {
            int n;
            while ((n = stream.read(chunk)) >= 0) {
                if (buffer.size() < max) {
                    buffer.write(chunk, 0, Math.min(n, max - buffer.size()));
                }
            }
        } catch (IOException e) {
            // stream closed by the kill
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }
}
