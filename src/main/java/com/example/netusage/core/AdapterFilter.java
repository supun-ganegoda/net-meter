package com.example.netusage.core;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

public final class AdapterFilter {
    private static final List<String> DEFAULT_EXCLUSIONS = List.of(
            "loopback",
            "pseudo",
            "virtual",
            "vmware",
            "virtualbox",
            "vbox",
            "hyper-v",
            "vethernet",
            "wsl",
            "docker",
            "bluetooth",
            "tap",
            "tun",
            "teredo",
            "isatap",
            "wan miniport",
            "npcap",
            "tailscale",
            "zerotier"
    );

    private final List<String> exclusionPatterns;
    private final List<Pattern> compiledPatterns;

    public AdapterFilter(Collection<String> exclusionPatterns) {
        Objects.requireNonNull(exclusionPatterns, "exclusionPatterns");
        this.exclusionPatterns = List.copyOf(exclusionPatterns);
        this.compiledPatterns = this.exclusionPatterns.stream()
                .filter(Objects::nonNull)
                .filter(pattern -> !pattern.isBlank())
                .map(pattern -> Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE))
                .toList();
    }

    public static AdapterFilter defaults() {
        return new AdapterFilter(DEFAULT_EXCLUSIONS);
    }

    public static List<String> defaultExclusions() {
        return DEFAULT_EXCLUSIONS;
    }

    public boolean isIncluded(String adapterName, String description) {
        String name = adapterName == null ? "" : adapterName;
        String adapterDescription = description == null ? "" : description;
        String candidate = (name + " " + adapterDescription).trim();

        if (candidate.isEmpty()) {
            return false;
        }

        return compiledPatterns.stream()
                .noneMatch(pattern -> pattern.matcher(candidate).find());
    }

    public List<String> exclusionPatterns() {
        return exclusionPatterns;
    }
}
