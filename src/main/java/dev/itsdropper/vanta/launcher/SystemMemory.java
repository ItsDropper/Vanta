package dev.itsdropper.vanta.launcher;

import java.lang.management.ManagementFactory;

/** Physical memory of this computer and how much of it Minecraft may sensibly use. */
public final class SystemMemory {
    private static volatile long cachedTotalMb = -1L;

    private SystemMemory() {
    }

    /** Total physical memory in MB, or 0 when it cannot be determined. */
    public static long totalMb() {
        long cached = cachedTotalMb;
        if (cached >= 0) return cached;
        long detected = 0L;
        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
                detected = os.getTotalMemorySize() / (1024L * 1024L);
            }
        } catch (Throwable ignored) {
            // Unknown: callers treat 0 as "no limit".
        }
        cachedTotalMb = detected;
        return detected;
    }

    /**
     * The most heap Minecraft should get on a computer with {@code physicalMb}: at least 2 GB, or a quarter
     * of the machine, stays free for the system. Returns {@link Integer#MAX_VALUE} when memory is unknown.
     */
    public static int recommendedMaxMb(long physicalMb) {
        if (physicalMb <= 0) return Integer.MAX_VALUE;
        long reserve = Math.max(2048L, physicalMb / 4L);
        return (int) Math.max(1024L, physicalMb - reserve);
    }

    public static int recommendedMaxMb() {
        return recommendedMaxMb(totalMb());
    }
}
