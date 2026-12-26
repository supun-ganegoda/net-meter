package com.example.netusage.store;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

public final class SettingsStore {
    private static final String FILE_NAME = "settings.json";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    public AppSettings load(Path dataDirectory) throws IOException {
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Path file = dataDirectory.resolve(FILE_NAME);
        if (!Files.exists(file)) {
            return AppSettings.defaults();
        }
        return OBJECT_MAPPER.readValue(file.toFile(), AppSettings.class);
    }

    public void save(Path dataDirectory, AppSettings settings) throws IOException {
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(settings, "settings");
        Files.createDirectories(dataDirectory);
        OBJECT_MAPPER.writeValue(dataDirectory.resolve(FILE_NAME).toFile(), settings);
    }
}
