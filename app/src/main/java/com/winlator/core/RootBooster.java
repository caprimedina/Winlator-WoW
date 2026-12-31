package com.winlator.core;

import android.content.Context;
import android.os.Build;
import android.os.Process;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Optional root booster: when enabled and `su` is available, tunes CPU/GPU governors,
 * swappiness, oom_score_adj and process priority while a game runs, then restores
 * the original values when the game exits.
 */
public abstract class RootBooster {
    public static final String PREF_ENABLE_ROOT_BOOST = "enable_root_boost";

    private static Boolean cachedRootAvailable = null;
    private static final Map<String, String> savedSysfsValues = new LinkedHashMap<>();
    private static boolean active = false;

    public static synchronized boolean isRootAvailable() {
        if (cachedRootAvailable != null) return cachedRootAvailable;
        boolean ok = false;
        java.lang.Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = br.readLine();
                ok = line != null && line.contains("uid=0");
            }
            p.waitFor();
        }
        catch (Throwable ignored) {
            ok = false;
        }
        finally {
            if (p != null) {
                try { p.destroy(); } catch (Throwable ignored) {}
            }
        }
        cachedRootAvailable = ok;
        return ok;
    }

    public static void applyAsync(Context context) {
        final int pid = Process.myPid();
        final long ramMb = PerformanceOptimizer.getTotalRamMb(context);
        final ArrayList<Integer> fastCores = PerformanceOptimizer.detectFastCoreIndices(
            Math.max(1, Runtime.getRuntime().availableProcessors())
        );

        Executors.newSingleThreadExecutor().execute(() -> {
            if (!isRootAvailable()) return;
            synchronized (RootBooster.class) {
                savedSysfsValues.clear();
                ArrayList<String> cmds = new ArrayList<>();

                // Boost Winlator process priority, protect from LMK, and enable Game Mode Performance
                cmds.add("renice -n -10 -p " + pid + " 2>/dev/null");
                cmds.add("echo -800 > /proc/" + pid + "/oom_score_adj 2>/dev/null");
                cmds.add("am kill-all 2>/dev/null");
                cmds.add("pm trim-caches 999999999999 2>/dev/null");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    cmds.add("cmd game mode performance " + context.getPackageName() + " 2>/dev/null");
                }

                // Save and lower swappiness on devices with >= 6 GB RAM
                if (ramMb >= 5500) {
                    String prevSwap = runSuRead("cat /proc/sys/vm/swappiness 2>/dev/null");
                    if (!prevSwap.isEmpty()) savedSysfsValues.put("/proc/sys/vm/swappiness", prevSwap);
                    cmds.add("echo 20 > /proc/sys/vm/swappiness 2>/dev/null");
                }

                // Save and set performance governor on fast CPU cores
                for (int core : fastCores) {
                    String govPath = "/sys/devices/system/cpu/cpu" + core + "/cpufreq/scaling_governor";
                    String prevGov = runSuRead("cat " + govPath + " 2>/dev/null");
                    if (!prevGov.isEmpty() && !savedSysfsValues.containsKey(govPath)) {
                        savedSysfsValues.put(govPath, prevGov);
                        cmds.add("echo performance > " + govPath + " 2>/dev/null");
                    }
                }

                // Save and set performance governor on Adreno/Mali GPU devfreq if present
                String gpuGovPaths = runSuRead(
                    "ls /sys/class/kgsl/kgsl-3d0/devfreq/governor /sys/class/devfreq/*mali*/governor 2>/dev/null"
                );
                if (!gpuGovPaths.isEmpty()) {
                    for (String govPath : gpuGovPaths.split("\n")) {
                        String trimmed = govPath.trim();
                        if (trimmed.isEmpty()) continue;
                        String prevGov = runSuRead("cat " + trimmed + " 2>/dev/null");
                        if (!prevGov.isEmpty() && !savedSysfsValues.containsKey(trimmed)) {
                            savedSysfsValues.put(trimmed, prevGov);
                            cmds.add("echo performance > " + trimmed + " 2>/dev/null");
                        }
                    }
                }

                runSuCommands(cmds);
                active = true;
            }
        });
    }

    public static void boostChildProcessesAsync() {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                Thread.sleep(2500);
                if (!isRootAvailable()) return;
                ArrayList<String> cmds = new ArrayList<>();
                for (ProcessHelper.PStat p : ProcessHelper.getChildProcesses()) {
                    if (p.pid > 0) {
                        cmds.add("renice -n -10 -p " + p.pid + " 2>/dev/null");
                    }
                }
                if (!cmds.isEmpty()) runSuCommands(cmds);
            }
            catch (Throwable ignored) {}
        });
    }

    public static void restoreAsync() {
        Executors.newSingleThreadExecutor().execute(() -> {
            synchronized (RootBooster.class) {
                if (!active || savedSysfsValues.isEmpty()) return;
                ArrayList<String> cmds = new ArrayList<>();
                for (Map.Entry<String, String> entry : savedSysfsValues.entrySet()) {
                    cmds.add("echo " + entry.getValue() + " > " + entry.getKey() + " 2>/dev/null");
                }
                runSuCommands(cmds);
                savedSysfsValues.clear();
                active = false;
            }
        });
    }

    private static String runSuRead(String command) {
        java.lang.Process p = null;
        StringBuilder out = new StringBuilder();
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", command});
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (out.length() > 0) out.append('\n');
                    out.append(line.trim());
                }
            }
            p.waitFor();
        }
        catch (Throwable ignored) {}
        finally {
            if (p != null) {
                try { p.destroy(); } catch (Throwable ignored) {}
            }
        }
        return out.toString().trim();
    }

    private static void runSuCommands(ArrayList<String> commands) {
        if (commands.isEmpty()) return;
        java.lang.Process p = null;
        try {
            p = Runtime.getRuntime().exec("su");
            try (DataOutputStream os = new DataOutputStream(p.getOutputStream())) {
                for (String cmd : commands) {
                    os.writeBytes(cmd + "\n");
                }
                os.writeBytes("exit\n");
                os.flush();
            }
            p.waitFor();
        }
        catch (Throwable ignored) {}
        finally {
            if (p != null) {
                try { p.destroy(); } catch (Throwable ignored) {}
            }
        }
    }
}
