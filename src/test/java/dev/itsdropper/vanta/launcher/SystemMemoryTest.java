package dev.itsdropper.vanta.launcher;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SystemMemoryTest {
    @Test
    void keepsRoomForTheSystem() {
        assertEquals(2048, SystemMemory.recommendedMaxMb(4096));
        assertEquals(6144, SystemMemory.recommendedMaxMb(8192));
        assertEquals(12288, SystemMemory.recommendedMaxMb(16384));
        assertEquals(24576, SystemMemory.recommendedMaxMb(32768));
    }

    @Test
    void unknownMemoryMeansNoLimit() {
        assertEquals(Integer.MAX_VALUE, SystemMemory.recommendedMaxMb(0));
    }
}
