package com.example.netusage.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public final class Autostart {
    private static final String RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    private static final String VALUE_NAME = "NetworkUsageWidget";

    private Autostart() {
    }

    public static boolean isEnabled() {
        try {
            CommandResult result = run(List.of("reg.exe", "query", RUN_KEY, "/v", VALUE_NAME));
            return result.exitCode() == 0;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            System.err.println("Failed to read autostart setting: " + exception.getMessage());
            return false;
        } catch (IOException exception) {
            System.err.println("Failed to read autostart setting: " + exception.getMessage());
            return false;
        }
    }

    public static void setEnabled(boolean enabled) throws IOException, InterruptedException {
        if (enabled) {
            String data = launchCommand().replace("\"", "\\\"");
            String command = "reg add \"" + RUN_KEY + "\" /v " + VALUE_NAME
                    + " /t REG_SZ /d \"" + data + "\" /f";
            CommandResult result = runCommandLine(command);
            if (result.exitCode() != 0) {
                throw new IOException("Failed to enable autostart: " + result.output());
            }
            return;
        }

        CommandResult result = run(List.of("reg.exe", "delete", RUN_KEY, "/v", VALUE_NAME, "/f"));
        if (result.exitCode() != 0 && !result.output().toLowerCase(Locale.ENGLISH).contains("unable to find")) {
            throw new IOException("Failed to disable autostart: " + result.output());
        }
    }

    public static String launchCommand() {
        String packagedPath = System.getProperty("jpackage.app-path");
        if (packagedPath != null && !packagedPath.isBlank()) {
            return quote(packagedPath) + " --tray";
        }

        String executable = ProcessHandle.current().info().command().orElse("java.exe");
        List<String> parts = new ArrayList<>();
        parts.add(quote(executable));
        ProcessHandle.current().info().arguments().ifPresent(arguments -> {
            for (String argument : arguments) {
                parts.add(quote(argument));
            }
        });
        if (!parts.contains("--tray")) {
            parts.add("--tray");
        }
        return String.join(" ", parts);
    }

    private static String quote(String value) {
        if (value.indexOf(' ') < 0 && value.indexOf('\t') < 0 && value.indexOf('"') < 0) {
            return value;
        }
        return "\"" + value.replace("\"", "\\\"") + "\"";
    }

    private static CommandResult run(List<String> command) throws IOException, InterruptedException {
        return execute(new ProcessBuilder(command));
    }

    private static CommandResult runCommandLine(String commandLine) throws IOException, InterruptedException {
        return execute(new ProcessBuilder("cmd.exe", "/c", commandLine));
    }

    private static CommandResult execute(ProcessBuilder builder) throws IOException, InterruptedException {
        Process process = builder
                .redirectErrorStream(true)
                .start();
        if (!process.waitFor(5, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("Registry command timed out");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        return new CommandResult(process.exitValue(), output);
    }

    private record CommandResult(int exitCode, String output) {
    }
}
