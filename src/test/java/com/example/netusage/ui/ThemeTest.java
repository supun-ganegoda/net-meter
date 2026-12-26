package com.example.netusage.ui;

import com.example.netusage.store.AppSettings.ThemeMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThemeTest {
    @Test
    void resolvesDarkLightAndSystemModes() {
        assertTrue(Theme.resolveDark(ThemeMode.DARK, false));
        assertTrue(Theme.resolveDark(ThemeMode.DARK, true));
        assertFalse(Theme.resolveDark(ThemeMode.LIGHT, true));
        assertFalse(Theme.resolveDark(ThemeMode.LIGHT, false));
        assertTrue(Theme.resolveDark(ThemeMode.SYSTEM, true));
        assertFalse(Theme.resolveDark(ThemeMode.SYSTEM, false));
    }
}
