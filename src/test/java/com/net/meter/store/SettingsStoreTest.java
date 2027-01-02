package com.net.meter.store;

import com.net.meter.core.AdapterFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void missingFileReturnsDefaults() throws Exception {
        SettingsStore store = new SettingsStore();

        AppSettings settings = store.load(tempDir);

        assertEquals(5, settings.sampleIntervalSeconds());
        assertEquals(AdapterFilter.defaultExclusions(), settings.adapterExclusions());
        assertFalse(settings.autostart());
        assertFalse(settings.alwaysOnTop());
        assertEquals(AppSettings.ThemeMode.SYSTEM, settings.theme());
        assertNull(settings.installPath());
        assertEquals(85, settings.packageSizeGb());
        assertEquals(16, settings.cycleStartDay());
    }

    @Test
    void roundTripsSettings() throws Exception {
        SettingsStore store = new SettingsStore();
        AppSettings original = new AppSettings(
                12,
                List.of("loopback", "vpn"),
                true,
                true,
                AppSettings.ThemeMode.DARK,
                "C:\\Apps\\NetworkUsageWidget\\NetworkUsageWidget.exe",
                100.0,
                200.0,
                460.0,
                600.0,
                50,
                1
        );

        store.save(tempDir, original);
        AppSettings loaded = store.load(tempDir);

        assertEquals(original, loaded);
    }

    @Test
    void intervalIsClampedAndDefaultsWhenUnset() {
        assertEquals(5, new AppSettings(0, List.of(), false, false, null, null, null, null, null, null, 0, 0).sampleIntervalSeconds());
        assertEquals(60, new AppSettings(999, List.of(), false, false, null, null, null, null, null, null, 0, 0).sampleIntervalSeconds());
        assertEquals(1, new AppSettings(1, List.of(), false, false, null, null, null, null, null, null, 0, 0).sampleIntervalSeconds());
        assertEquals(AppSettings.ThemeMode.SYSTEM,
                new AppSettings(5, List.of(), false, false, null, null, null, null, null, null, 0, 0).theme());
        assertTrue(new AppSettings(999, null, false, false, null, null, null, null, null, null, 0, 0).adapterExclusions().size() > 0);
        assertEquals(85, new AppSettings(5, List.of(), false, false, null, null, null, null, null, null, 0, 0).packageSizeGb());
        assertEquals(16, new AppSettings(5, List.of(), false, false, null, null, null, null, null, null, 0, 99).cycleStartDay());
        assertEquals(28, new AppSettings(5, List.of(), false, false, null, null, null, null, null, null, 0, 28).cycleStartDay());
    }
}
