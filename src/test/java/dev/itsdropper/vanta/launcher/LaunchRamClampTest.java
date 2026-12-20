package dev.itsdropper.vanta.launcher;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LaunchRamClampTest {
    @Test
    void lowersHeapOnSmallMachines() {
        assertEquals(2048, LaunchDataBuilder.clampRamToSystem(4096, 4096));
        assertEquals(4096, LaunchDataBuilder.clampRamToSystem(6144, 6144));
    }

    @Test
    void leavesNormalRequestsAlone() {
        assertEquals(4096, LaunchDataBuilder.clampRamToSystem(4096, 16384));
        assertEquals(12288, LaunchDataBuilder.clampRamToSystem(16384, 16384));
        assertEquals(4096, LaunchDataBuilder.clampRamToSystem(4096, 0));
    }
}
