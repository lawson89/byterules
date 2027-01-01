package io.byterules.demo.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Demo service executing commands via {@link ProcessBuilder} so shell-blocking rules can be
 * exercised interactively.
 */
public final class CommandService {

    private static final int MAX_OUTPUT_BYTES = 4096;
    private static final long TIMEOUT_SECONDS = 3L;

    /** Executes the tokenized command line with a bounded timeout and captures the outcome. */
    public ServiceOutcome execute(String commandLine) {
        if (commandLine == null || commandLine.trim().isEmpty()) {
            return new ServiceOutcome(
                    ServiceOutcome.Status.ERROR,
                    "Empty command",
                    "Please enter a command to execute.",
                    "");
        }
        List<String> tokens = tokenize(commandLine);
        if (tokens.isEmpty()) {
            return new ServiceOutcome(
                    ServiceOutcome.Status.ERROR,
                    "Empty command",
                    "Please enter a valid command.",
                    "");
        }

        ProcessBuilder pb = new ProcessBuilder(tokens);
        pb.redirectErrorStream(true);
        try {
            Process process = pb.start();
            String output = readBounded(process.getInputStream());
            boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new ServiceOutcome(
                        ServiceOutcome.Status.ERROR,
                        "Command timed out",
                        "Process exceeded " + TIMEOUT_SECONDS + "s timeout.",
                        output);
            }
            int exitCode = process.exitValue();
            return new ServiceOutcome(
                    ServiceOutcome.Status.ALLOWED,
                    "Command executed (exit " + exitCode + ")",
                    "Command: " + String.join(" ", tokens),
                    output);
        } catch (SecurityException se) {
            return new ServiceOutcome(
                    ServiceOutcome.Status.BLOCKED,
                    "Blocked by ByteRules",
                    se.getMessage(),
                    "Command attempted: " + String.join(" ", tokens));
        } catch (IOException ioe) {
            return new ServiceOutcome(
                    ServiceOutcome.Status.ERROR,
                    "Command failed to start",
                    ioe.getMessage(),
                    "");
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return new ServiceOutcome(
                    ServiceOutcome.Status.ERROR,
                    "Command interrupted",
                    ie.getMessage(),
                    "");
        }
    }

    static List<String> tokenize(String commandLine) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;
        for (int i = 0; i < commandLine.length(); i++) {
            char ch = commandLine.charAt(i);
            if (ch == '\'' && !inDoubleQuote) {
                inSingleQuote = !inSingleQuote;
            } else if (ch == '"' && !inSingleQuote) {
                inDoubleQuote = !inDoubleQuote;
            } else if (Character.isWhitespace(ch) && !inSingleQuote && !inDoubleQuote) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(ch);
            }
        }
        if (current.length() > 0) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    private static String readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[512];
        int total = 0;
        int read;
        while ((read = input.read(chunk)) != -1) {
            int remaining = MAX_OUTPUT_BYTES - total;
            if (remaining <= 0) {
                break;
            }
            int toWrite = Math.min(read, remaining);
            buffer.write(chunk, 0, toWrite);
            total += toWrite;
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }
}
