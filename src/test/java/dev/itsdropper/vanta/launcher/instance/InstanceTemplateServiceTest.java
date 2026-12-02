package dev.itsdropper.vanta.launcher.instance;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class InstanceTemplateServiceTest {

    @Test
    void normalizesTemplateNamesAndOptionalPackExtension() throws Exception {
        assertEquals("Performance Setup",
                InstanceTemplateService.safeTemplateFilename(" Performance Setup "));
        assertEquals("My-Template",
                InstanceTemplateService.safeTemplateFilename("My-Template.vpack"));
        assertEquals("Build_Test",
                InstanceTemplateService.safeTemplateFilename("Build/Test"));
    }

    @Test
    void rejectsBlankAndReservedTemplateNames() {
        assertThrows(IOException.class,
                () -> InstanceTemplateService.safeTemplateFilename(" "));
        assertThrows(IOException.class,
                () -> InstanceTemplateService.safeTemplateFilename("CON"));
        assertThrows(IOException.class,
                () -> InstanceTemplateService.safeTemplateFilename("COM1.txt"));
        assertThrows(IOException.class,
                () -> InstanceTemplateService.safeTemplateFilename(".."));
    }

    @Test
    void boundsTemplateFilenameLength() throws Exception {
        assertTrue(InstanceTemplateService.safeTemplateFilename("x".repeat(100)).length() <= 64);
    }
}
