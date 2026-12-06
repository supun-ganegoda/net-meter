package com.example.netusage.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public final class BootDetector {
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(10);
    private static final String BOOT_TIME_SCRIPT = """
            [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
            (Get-CimInstance Win32_OperatingSystem).LastBootUpTime.ToUniversalTime().ToString('o')
            """;

    public Optional<Instant> currentBootTime() {
        try {
            String output = runPowerShell(BOOT_TIME_SCRIPT);
            if (output.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(Instant.parse(output));
        } catch (Exception exception) {
            System.err.println("Unable to determine boot time: " + exception.getMessage());
            return Optional.empty();
        }
    }

    public boolean hasRebootedSince(Instant previousBootTime) {
        Objects.requireNonNull(previousBootTime, "previousBootTime");
        return currentBootTime()
                .map(currentBootTime -> currentBootTime.isAfter(previousBootTime.plusSeconds(2)))
                .orElse(false);
    }

    private static String runPowerShell(String script) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy",
                "Bypass",
                "-Command",
                script
        ).redirectErrorStream(true).start();

        try {
            if (!process.waitFor(COMMAND_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("PowerShell command timed out");
            }

            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!output.isEmpty() && output.charAt(0) == '\uFEFF') {
                output = output.substring(1);
            }
            if (process.exitValue() != 0) {
                throw new IOException("PowerShell command failed: " + output);
            }
            return output;
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw exception;
        }
    }
}
