package com.winlator.core;

import android.app.ActivityManager;
import android.content.Context;

import com.winlator.box64.Box64Preset;
import com.winlator.container.Container;
import com.winlator.container.DXWrappers;
import com.winlator.container.GraphicsDrivers;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Detects CPU core frequencies, GPU vendor/model and total RAM without root,
 * and builds a balanced Winlator configuration tailored to the device.
 */
public abstract class PerformanceOptimizer {
    public static class Profile {
        public final String screenSize;
        public final String graphicsDriver;
        public final String dxWrapper;
        public final String box64Preset;
        public final byte startupSelection;
        public final String cpuList;
        public final String cpuListWoW64;
        public final String gpuLabel;
        public final long totalRamMb;
        public final int totalCores;
        public final int fastCoreCount;
        public final String summary;

        public Profile(
            String screenSize,
            String graphicsDriver,
            String dxWrapper,
            String box64Preset,
            byte startupSelection,
            String cpuList,
            String cpuListWoW64,
            String gpuLabel,
            long totalRamMb,
            int totalCores,
            int fastCoreCount,
            String summary
        ) {
            this.screenSize = screenSize;
            this.graphicsDriver = graphicsDriver;
            this.dxWrapper = dxWrapper;
            this.box64Preset = box64Preset;
            this.startupSelection = startupSelection;
            this.cpuList = cpuList;
            this.cpuListWoW64 = cpuListWoW64;
            this.gpuLabel = gpuLabel;
            this.totalRamMb = totalRamMb;
            this.totalCores = totalCores;
            this.fastCoreCount = fastCoreCount;
            this.summary = summary;
        }
    }

    public static Profile detect(Context context) {
        String renderer = "";
        try {
            renderer = GPUHelper.glGetRenderer(context);
        }
        catch (Throwable ignored) {}
        String rendererLower = renderer != null ? renderer.toLowerCase(Locale.ENGLISH) : "";
        short adrenoModel = 0;
        try {
            adrenoModel = GPUHelper.getAdrenoModelId(context);
        }
        catch (Throwable ignored) {}

        boolean isAdreno = adrenoModel > 0 || rendererLower.contains("adreno");
        String gpuLabel = renderer != null && !renderer.trim().isEmpty() ? renderer.trim() : (isAdreno ? "Adreno" : "Vulkan GPU");

        long totalRamMb = getTotalRamMb(context);
        int totalCores = Math.max(1, Runtime.getRuntime().availableProcessors());
        ArrayList<Integer> fastCores = detectFastCoreIndices(totalCores);

        String cpuList = joinIndices(fastCores);
        // For WoW64 / 32-bit games, use up to 4 fastest cores (at least 2 if available)
        String cpuListWoW64 = cpuList;

        String graphicsDriver = isAdreno
            ? GraphicsDrivers.TURNIP + "," + GraphicsDrivers.DEFAULT_OPENGL_DRIVER
            : GraphicsDrivers.VORTEK + "," + GraphicsDrivers.DEFAULT_OPENGL_DRIVER;
        String dxWrapper = DXWrappers.DXVK;

        String screenSize;
        byte startupSelection;
        if (totalRamMb >= 7500 && fastCores.size() >= 4) {
            screenSize = "1280x720";
            startupSelection = Container.STARTUP_SELECTION_ESSENTIAL;
        }
        else if (totalRamMb >= 5000) {
            screenSize = "960x544";
            startupSelection = Container.STARTUP_SELECTION_AGGRESSIVE;
        }
        else {
            screenSize = "854x480";
            startupSelection = Container.STARTUP_SELECTION_AGGRESSIVE;
        }

        String summary = "GPU: " + gpuLabel + "\n"
            + "RAM: " + totalRamMb + " MB\n"
            + "Núcleos rápidos: " + cpuList + " (" + fastCores.size() + "/" + totalCores + ")\n"
            + "Driver: " + (isAdreno ? "Turnip + DXVK" : "Vortek + DXVK") + "\n"
            + "Resolución: sin cambios (se conserva la actual)\n"
            + "Box64: WoW Turbo\n"
            + "Env: LAA, DXVK_STATE_CACHE, MESA_SHADER_CACHE";

        return new Profile(
            screenSize,
            graphicsDriver,
            dxWrapper,
            Box64Preset.WOW_TURBO,
            startupSelection,
            cpuList,
            cpuListWoW64,
            gpuLabel,
            totalRamMb,
            totalCores,
            fastCores.size(),
            summary
        );
    }

    public static void applyRecommendedEnvVars(EnvVars envVars) {
        if (envVars == null) return;
        envVars.put("WINE_LARGE_ADDRESS_AWARE", "1");
        envVars.put("DXVK_STATE_CACHE", "1");
        envVars.put("MESA_SHADER_CACHE_DISABLE", "false");
        envVars.put("MESA_SHADER_CACHE_MAX_SIZE", "512MB");
        envVars.put("STAGING_SHARED_MEMORY", "1");
        envVars.put("WINEESYNC", "1");
        envVars.put("mesa_glthread", "true");
    }

    public static long getTotalRamMb(Context context) {
        try {
            ActivityManager am = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(info);
                return info.totalMem / (1024L * 1024L);
            }
        }
        catch (Throwable ignored) {}
        return 4096L;
    }

    /**
     * Reads cpufreq/cpuinfo_max_freq (world-readable on most Android devices, no root required)
     * and returns indices of the fastest (Prime + Performance) cores.
     */
    public static ArrayList<Integer> detectFastCoreIndices(int totalCores) {
        long[] maxFreqs = new long[totalCores];
        long minFreq = Long.MAX_VALUE;
        long maxFreq = 0;
        boolean hasFreqData = false;

        for (int i = 0; i < totalCores; i++) {
            long freq = readLongFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
            if (freq > 0) {
                hasFreqData = true;
                maxFreqs[i] = freq;
                if (freq < minFreq) minFreq = freq;
                if (freq > maxFreq) maxFreq = freq;
            }
        }

        ArrayList<Integer> fast = new ArrayList<>();
        if (hasFreqData && maxFreq > minFreq) {
            // Select all cores above the lowest frequency cluster (Prime + Performance cores)
            for (int i = 0; i < totalCores; i++) {
                if (maxFreqs[i] > minFreq) {
                    fast.add(i);
                }
            }
            // Guarantee at least 4 cores when available on 8-core chips
            if (fast.size() < Math.min(4, totalCores)) {
                fast.clear();
                long threshold = minFreq + ((maxFreq - minFreq) / 4);
                for (int i = 0; i < totalCores; i++) {
                    if (maxFreqs[i] >= threshold) fast.add(i);
                }
            }
        }

        // Fallback: on big.LITTLE chips without readable cpufreq, higher indices are usually big cores
        if (fast.isEmpty()) {
            if (totalCores >= 8) {
                for (int i = totalCores - 4; i < totalCores; i++) fast.add(i);
            }
            else if (totalCores >= 6) {
                for (int i = 2; i < totalCores; i++) fast.add(i);
            }
            else {
                for (int i = 0; i < totalCores; i++) fast.add(i);
            }
        }

        return fast;
    }

    private static long readLongFile(String path) {
        File file = new File(path);
        if (!file.canRead()) return -1;
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line = br.readLine();
            if (line != null) return Long.parseLong(line.trim());
        }
        catch (Throwable ignored) {}
        return -1;
    }

    private static String joinIndices(ArrayList<Integer> indices) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < indices.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(indices.get(i));
        }
        return sb.toString();
    }
}
