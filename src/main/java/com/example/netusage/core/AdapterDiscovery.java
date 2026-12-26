package com.example.netusage.core;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class AdapterDiscovery {
    private static final String STATS_SCRIPT = """
            [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
            $adapters = @{}
            Get-NetAdapter -ErrorAction SilentlyContinue | ForEach-Object { $adapters[$_.Name] = $_.InterfaceDescription }
            $rows = @(Get-NetAdapterStatistics -ErrorAction SilentlyContinue | ForEach-Object {
                [PSCustomObject]@{
                    name = $_.Name
                    description = $adapters[$_.Name]
                    receivedBytes = [long]$_.ReceivedBytes
                    sentBytes = [long]$_.SentBytes
                }
            })
            ConvertTo-Json -InputObject $rows -Compress -Depth 3
            """;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private AdapterDiscovery() {
    }

    public static List<AdapterInfo> load() throws IOException, InterruptedException {
        return load(Duration.ofSeconds(10));
    }

    public static List<AdapterInfo> load(Duration timeout) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy",
                "Bypass",
                "-Command",
                STATS_SCRIPT
        ).redirectErrorStream(true).start();

        try {
            if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("Network adapter query timed out");
            }

            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!output.isEmpty() && output.charAt(0) == '\uFEFF') {
                output = output.substring(1);
            }
            if (process.exitValue() != 0) {
                throw new IOException("Network adapter query failed: " + output);
            }
            if (output.isBlank()) {
                return List.of();
            }

            JsonNode root = OBJECT_MAPPER.readTree(output);
            if (root.isArray()) {
                return OBJECT_MAPPER.convertValue(root, new TypeReference<List<AdapterInfo>>() {
                });
            }
            if (root.isObject()) {
                return List.of(OBJECT_MAPPER.treeToValue(root, AdapterInfo.class));
            }
            throw new IOException("Unexpected network adapter output: " + output);
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw exception;
        }
    }

    public record AdapterInfo(String name, String description, long receivedBytes, long sentBytes) {
        public AdapterInfo(String name, String description, long receivedBytes, long sentBytes) {
            this.name = name == null ? "" : name;
            this.description = description == null ? "" : description;
            this.receivedBytes = receivedBytes;
            this.sentBytes = sentBytes;
        }

        public long totalBytes() {
            return receivedBytes + sentBytes;
        }
    }
}
