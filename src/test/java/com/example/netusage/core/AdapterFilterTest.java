package com.example.netusage.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdapterFilterTest {
    @Test
    void defaultFilterExcludesLoopbackAndCommonVirtualAdapters() {
        AdapterFilter filter = AdapterFilter.defaults();

        assertFalse(filter.isIncluded("Loopback Pseudo-Interface 1", "Software Loopback Interface 1"));
        assertFalse(filter.isIncluded("vEthernet (WSL)", "Hyper-V Virtual Ethernet Adapter"));
        assertFalse(filter.isIncluded("Ethernet 3", "VirtualBox Host-Only Ethernet Adapter"));
        assertFalse(filter.isIncluded("Bluetooth Network Connection", "Bluetooth Device (Personal Area Network)"));
    }

    @Test
    void defaultFilterIncludesPhysicalAdapters() {
        AdapterFilter filter = AdapterFilter.defaults();

        assertTrue(filter.isIncluded("Wi-Fi", "Realtek RTL8852AE WiFi 6 802.11ax PCIe Adapter"));
        assertTrue(filter.isIncluded("Ethernet", "Realtek PCIe GbE Family Controller"));
    }

    @Test
    void customPatternsAreAppliedCaseInsensitively() {
        AdapterFilter filter = new AdapterFilter(List.of("wi-fi", "ethernet"));

        assertFalse(filter.isIncluded("WI-FI", "Physical adapter"));
        assertFalse(filter.isIncluded("Ethernet 2", "Physical adapter"));
        assertTrue(filter.isIncluded("Cellular", "Mobile broadband adapter"));
    }

    @Test
    void blankAdapterDetailsAreExcluded() {
        AdapterFilter filter = AdapterFilter.defaults();

        assertFalse(filter.isIncluded(null, null));
        assertFalse(filter.isIncluded("", ""));
    }
}
