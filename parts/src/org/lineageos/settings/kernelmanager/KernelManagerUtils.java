/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.kernelmanager;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Debug;
import android.os.StatFs;
import android.os.SystemProperties;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

public final class KernelManagerUtils {

    private static final String TAG = "KernelManagerUtils";

    private static final String[] STORAGE_BLOCKS = {
            "sda", "sdb", "sdc", "sdd", "sde", "sdf"
    };

    private static final String[][] PARTITION_MOUNT_LABELS = {
            {"/data",   "Data"},
            {"/system", "System"},
            {"/vendor", "Vendor"},
    };

    private static final int ZONE_CPUSS_0 = 34;
    private static final int ZONE_CPUSS_1 = 35;
    private static final int ZONE_GPUSS_0 = 40;
    private static final int ZONE_GPUSS_1 = 41;

    private static final int[] CPU_POLICIES = {0, 6};

    private static String pairedGpuGovernor(String cpuProfile) {
        switch (cpuProfile) {
            case "performance": return "performance";
            case "powersave":   return "powersave";
            default:            return "msm-adreno-tz";
        }
    }

    // ── Data classes ──────────────────────────────────────────────────────────

    public static final class AppMemoryInfo {
        public String packageName;
        public double memoryMb;
        public int pid;
    }

    public static final class AppCpuInfo {
        public String processName;
        public float  cpuPercentage;
        public int    pid;
    }

    public static final class ProcessEntry {
        public String  processName;
        public String  packageName;
        public int     pid;
        public int     uid;
        public float   cpuPercent;
        public double  ramMb;
        public double  rxKb;
        public double  txKb;
        public boolean isFrozen;
        public String[] pkgList;
    }

    public static final class PartitionInfo {
        public String label;
        public String mountPath;
        public long   totalMb;
        public long   usedMb;
        public long   freeMb;
        public int    usedPercent;
    }

    public static final class DiskStats {
        public long readKbps;
        public long writeKbps;
    }

    public static final class BatteryMetrics {
        public int    healthPct;
        public int    cycleCount;
        public double currentMa;
        public double voltageVolts;
        public double realCapacityMah;
        public double designCapacityMah;
        public String status;
        public float  tempC;
    }

    public static final class AppResourceProfile {
        public String processName;
        public String packageName;
        public double ramUsedMb;
        public double estimatedDrainMw;
        public String drainCategory;
    }

    public static final class WakeupSourceInfo {
        public String name;
        public long   totalTimeMs;
        public long   activeCount;
        public long   wakeupCount;
        public long   maxTimeMs;
    }

    // ── Ring-buffer caches ────────────────────────────────────────────────────

    private static final int CACHE_SIZE = 60;

    private static final HashMap<Integer, long[]>  sCpuCache          = new HashMap<>();
    private static final HashMap<Integer, Integer> sCpuHead           = new HashMap<>();
    private static final HashMap<Integer, Integer> sCpuCacheSizeTrack = new HashMap<>();

    private static final long[]  sGpuCache  = new long[CACHE_SIZE];
    private static int sGpuHead  = 0;
    private static int sGpuCount = 0;

    private static final float[] sRamCache  = new float[CACHE_SIZE];
    private static int sRamHead  = 0;
    private static int sRamCount = 0;

    private static final float[] sNetRxCache  = new float[CACHE_SIZE];
    private static final float[] sNetTxCache  = new float[CACHE_SIZE];
    private static int sNetHead  = 0;
    private static int sNetCount = 0;

    private static final float[] sStorageReadCache  = new float[CACHE_SIZE];
    private static final float[] sStorageWriteCache = new float[CACHE_SIZE];
    private static int sStorageHead  = 0;
    private static int sStorageCount = 0;

    private static final float[] sBatteryCurrentCache = new float[CACHE_SIZE];
    private static int sBatteryCurrentHead  = 0;
    private static int sBatteryCurrentCount = 0;

    // ── Cache accessors ───────────────────────────────────────────────────────

    public static synchronized void updateCpuCache(int core, long freq) {
        long[] arr = sCpuCache.get(core);
        if (arr == null) {
            arr = new long[CACHE_SIZE];
            sCpuCache.put(core, arr);
            sCpuHead.put(core, 0);
            sCpuCacheSizeTrack.put(core, 0);
        }
        int head  = sCpuHead.get(core);
        int count = sCpuCacheSizeTrack.get(core);
        if (count < CACHE_SIZE) {
            arr[count++] = freq;
        } else {
            arr[head] = freq;
            head = (head + 1) % CACHE_SIZE;
        }
        sCpuHead.put(core, head);
        sCpuCacheSizeTrack.put(core, count);
    }

    public static synchronized long[] getCpuCache(int core) {
        long[] arr = sCpuCache.get(core);
        if (arr == null) return new long[0];
        int head  = sCpuHead.getOrDefault(core, 0);
        int count = sCpuCacheSizeTrack.getOrDefault(core, 0);
        if (count == 0) return new long[0];
        long[] result = new long[count];
        for (int i = 0; i < count; i++) result[i] = arr[(head + i) % CACHE_SIZE];
        return result;
    }

    public static synchronized void updateGpuCache(long freq) {
        if (sGpuCount < CACHE_SIZE) { sGpuCache[sGpuCount++] = freq; }
        else { sGpuCache[sGpuHead] = freq; sGpuHead = (sGpuHead + 1) % CACHE_SIZE; }
    }

    public static synchronized long[] getGpuCache() {
        if (sGpuCount == 0) return new long[0];
        long[] result = new long[sGpuCount];
        for (int i = 0; i < sGpuCount; i++) result[i] = sGpuCache[(sGpuHead + i) % CACHE_SIZE];
        return result;
    }

    public static synchronized void updateRamCache(float usedKb) {
        if (sRamCount < CACHE_SIZE) { sRamCache[sRamCount++] = usedKb; }
        else { sRamCache[sRamHead] = usedKb; sRamHead = (sRamHead + 1) % CACHE_SIZE; }
    }

    public static synchronized float[] getRamCache() {
        if (sRamCount == 0) return new float[0];
        float[] result = new float[sRamCount];
        for (int i = 0; i < sRamCount; i++) result[i] = sRamCache[(sRamHead + i) % CACHE_SIZE];
        return result;
    }

    public static synchronized void updateNetCache(float rx, float tx) {
        if (sNetCount < CACHE_SIZE) {
            sNetRxCache[sNetCount] = rx; sNetTxCache[sNetCount] = tx; sNetCount++;
        } else {
            sNetRxCache[sNetHead] = rx; sNetTxCache[sNetHead] = tx;
            sNetHead = (sNetHead + 1) % CACHE_SIZE;
        }
    }

    public static synchronized float[] getNetRxCache() {
        if (sNetCount == 0) return new float[0];
        float[] r = new float[sNetCount];
        for (int i = 0; i < sNetCount; i++) r[i] = sNetRxCache[(sNetHead + i) % CACHE_SIZE];
        return r;
    }

    public static synchronized float[] getNetTxCache() {
        if (sNetCount == 0) return new float[0];
        float[] r = new float[sNetCount];
        for (int i = 0; i < sNetCount; i++) r[i] = sNetTxCache[(sNetHead + i) % CACHE_SIZE];
        return r;
    }

    public static synchronized void updateStorageCache(float read, float write) {
        if (sStorageCount < CACHE_SIZE) {
            sStorageReadCache[sStorageCount] = read;
            sStorageWriteCache[sStorageCount] = write;
            sStorageCount++;
        } else {
            sStorageReadCache[sStorageHead]  = read;
            sStorageWriteCache[sStorageHead] = write;
            sStorageHead = (sStorageHead + 1) % CACHE_SIZE;
        }
    }

    public static synchronized float[] getStorageReadCache() {
        if (sStorageCount == 0) return new float[0];
        float[] r = new float[sStorageCount];
        for (int i = 0; i < sStorageCount; i++) r[i] = sStorageReadCache[(sStorageHead + i) % CACHE_SIZE];
        return r;
    }

    public static synchronized float[] getStorageWriteCache() {
        if (sStorageCount == 0) return new float[0];
        float[] r = new float[sStorageCount];
        for (int i = 0; i < sStorageCount; i++) r[i] = sStorageWriteCache[(sStorageHead + i) % CACHE_SIZE];
        return r;
    }

    public static synchronized void updateBatteryCurrentCache(float mA) {
        if (sBatteryCurrentCount < CACHE_SIZE) { sBatteryCurrentCache[sBatteryCurrentCount++] = mA; }
        else { sBatteryCurrentCache[sBatteryCurrentHead] = mA; sBatteryCurrentHead = (sBatteryCurrentHead + 1) % CACHE_SIZE; }
    }

    public static synchronized float[] getBatteryCurrentCache() {
        if (sBatteryCurrentCount == 0) return new float[0];
        float[] r = new float[sBatteryCurrentCount];
        for (int i = 0; i < sBatteryCurrentCount; i++) r[i] = sBatteryCurrentCache[(sBatteryCurrentHead + i) % CACHE_SIZE];
        return r;
    }

    // ── Process / CPU tracking ────────────────────────────────────────────────

    private static final HashMap<Integer, Long> sPidJiffies    = new HashMap<>();
    private static long    sLastTotalJiffies  = 0;
    private static boolean sCpuSnapshotReady  = false;
    private static int     sCpuCount          = -1;

    private static final HashMap<Integer, long[]> sUidNetCache = new HashMap<>();

    private static long sLastCpuTime  = 0;
    private static long sLastIdleTime = 0;

    // ── Governor / tunables ───────────────────────────────────────────────────

    public static List<String> getAvailableCpuGovernors() {
        String path = "/sys/devices/system/cpu/cpufreq/policy0/scaling_available_governors";
        String raw  = readNode(path);
        if (raw.isEmpty()) return new ArrayList<>(Arrays.asList("schedutil", "performance", "powersave"));
        return new ArrayList<>(Arrays.asList(raw.trim().split("\\s+")));
    }

    public static String getCurrentCpuGovernor() {
        String val = readNode("/sys/devices/system/cpu/cpufreq/policy0/scaling_governor");
        return val.isEmpty() ? "schedutil" : val;
    }

    public static boolean setCpuGovernor(String governor) {
        boolean any = false;
        for (int policy : CPU_POLICIES) {
            String path = "/sys/devices/system/cpu/cpufreq/policy" + policy + "/scaling_governor";
            if (writeNode(path, governor)) any = true;
        }
        return any;
    }

    public static boolean applyGovernorProfile(String profile) {
        boolean cpuOk = setCpuGovernor(profile);
        boolean gpuOk = setGpuGovernor(pairedGpuGovernor(profile));
        return cpuOk || gpuOk;
    }

    private static final String GPU_DEVFREQ_PATH = "/sys/class/kgsl/kgsl-3d0/devfreq";

    public static List<String> getAvailableGpuGovernors() {
        String raw = readNode(GPU_DEVFREQ_PATH + "/available_governors");
        if (raw.isEmpty()) return new ArrayList<>(Arrays.asList("msm-adreno-tz", "performance", "powersave"));
        return new ArrayList<>(Arrays.asList(raw.trim().split("\\s+")));
    }

    public static String getCurrentGpuGovernor() {
        String val = readNode(GPU_DEVFREQ_PATH + "/governor");
        return val.isEmpty() ? "msm-adreno-tz" : val;
    }

    public static boolean setGpuGovernor(String governor) {
        return writeNode(GPU_DEVFREQ_PATH + "/governor", governor);
    }

    // ── CPU metrics ───────────────────────────────────────────────────────────

    public static long getCpuFreq(int core) {
        String val = readNode("/sys/devices/system/cpu/cpu" + core + "/cpufreq/scaling_cur_freq");
        return parseLongSafe(val);
    }

    public static long getCpuMaxFreq(int core) {
        String val = readNode("/sys/devices/system/cpu/cpu" + core + "/cpufreq/scaling_max_freq");
        long v = parseLongSafe(val);
        return v > 0 ? v : 2_000_000L;
    }

    public static int getCpuCount() {
        if (sCpuCount > 0) return sCpuCount;
        int count = 0;
        while (new File("/sys/devices/system/cpu/cpu" + count).exists()) count++;
        sCpuCount = count > 0 ? count : 8;
        return sCpuCount;
    }

    public static String getSoCName() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && Build.SOC_MODEL != null && !Build.SOC_MODEL.isEmpty()) {
            return Build.SOC_MODEL.toUpperCase();
        }
        return Build.HARDWARE.toUpperCase();
    }

    public static String getCpuCacheInfo() {
        String l3 = readNode("/sys/devices/system/cpu/cpu0/cache/index3/size");
        if (!l3.isEmpty()) return "L3: " + l3;
        String l2 = readNode("/sys/devices/system/cpu/cpu0/cache/index2/size");
        return !l2.isEmpty() ? "L2: " + l2 : "Cache: Shared L2/L3";
    }

    public static String getCpuTemperature() {
        double t0 = readThermalZoneC(ZONE_CPUSS_0);
        double t1 = readThermalZoneC(ZONE_CPUSS_1);
        if (t0 > 0 && t1 > 0) return String.format("%.0f°C / %.0f°C", t0, t1);
        if (t0 > 0) return String.format("%.0f°C", t0);
        if (t1 > 0) return String.format("%.0f°C", t1);

        double maxSilver = 0, maxGold = 0;
        for (int z = 28; z <= 33; z++) { double t = readThermalZoneC(z); if (t > maxSilver) maxSilver = t; }
        for (int z = 36; z <= 39; z++) { double t = readThermalZoneC(z); if (t > maxGold)   maxGold   = t; }
        if (maxSilver > 0 || maxGold > 0)
            return String.format("%.0f°C / %.0f°C", maxSilver, maxGold);
        return "N/A";
    }

    // ── GPU metrics ───────────────────────────────────────────────────────────

    public static long getGpuFreq() {
        String val = readNode("/sys/class/kgsl/kgsl-3d0/gpuclk");
        return parseLongSafe(val);
    }

    public static long getGpuMaxFreq() {
        String val = readNode("/sys/class/kgsl/kgsl-3d0/max_gpuclk");
        long v = parseLongSafe(val);
        return v > 0 ? v : 610_000_000L;
    }

    public static String getGpuModel() {
        String val = readNode("/sys/class/kgsl/kgsl-3d0/gpu_model");
        return val.isEmpty() ? "Adreno (Unknown)" : val;
    }

    public static int getGpuBusyPercentage() {
        String val = readNode("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage");
        if (val.isEmpty()) return 0;
        try { return Integer.parseInt(val.replaceAll("[^0-9]", "").trim()); }
        catch (NumberFormatException e) { return 0; }
    }

    public static int getGpuResetCount() {
        return (int) parseLongSafe(readNode("/sys/class/kgsl/kgsl-3d0/reset_count"));
    }

    public static String getGpuPowerLevelInfo() {
        String cur = readNode("/sys/class/kgsl/kgsl-3d0/default_pwrlevel");
        String max = readNode("/sys/class/kgsl/kgsl-3d0/num_pwrlevels");
        if (cur.isEmpty() || max.isEmpty()) return "Dynamic Scaling";
        return "Level " + cur + " [Max steps: " + max + "]";
    }

    public static String getGpuFreqTable() {
        String val = readNode("/sys/class/kgsl/kgsl-3d0/freq_table_mhz");
        if (val.isEmpty()) return "Dynamic scaling";
        String[] mhzValues = val.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < mhzValues.length; i++) {
            if (i > 0) sb.append("  |  ");
            sb.append(mhzValues[i]).append(" MHz");
        }
        return sb.toString();
    }

    public static String getGpuTemperature() {
        double t0 = readThermalZoneC(ZONE_GPUSS_0);
        double t1 = readThermalZoneC(ZONE_GPUSS_1);
        double avg = 0; int cnt = 0;
        if (t0 > 0) { avg += t0; cnt++; }
        if (t1 > 0) { avg += t1; cnt++; }
        if (cnt > 0) {
            avg /= cnt;
            String step   = readNode("/sys/class/thermal/thermal_zone63/temp");
            long   stepVal = parseLongSafe(step);
            return String.format("%.0f°C%s", avg, stepVal > 0 ? " ⚠" : "");
        }
        return getCpuTemperature();
    }

    // ── Network ───────────────────────────────────────────────────────────────

    /**
     * Returns cumulative {rxBytes, txBytes} for wlan0/rmnet_data since boot —
     * these are raw kernel counters from /proc/net/dev that only reset on
     * reboot. Callers computing a live rate should track their own previous
     * sample and take the delta; callers wanting a "since boot" total display
     * (e.g. NetworkDetailsActivity) can use these values directly.
     */
    public static long[] getNetworkTrafficBytes() {
        long rxTotal = 0, txTotal = 0;
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/net/dev"))) {
            String line;
            while ((line = br.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("wlan0") && !trimmed.startsWith("rmnet_data")) continue;
                String[] tokens = trimmed.split("\\s+");
                if (tokens.length > 9) {
                    rxTotal += parseLongSafe(tokens[1]);
                    txTotal += parseLongSafe(tokens[9]);
                }
            }
        } catch (IOException ignored) {}
        return new long[]{rxTotal, txTotal};
    }

    // ── RAM / memory ──────────────────────────────────────────────────────────

    public static long[] getMemInfo() {
        long total = 0, available = 0;
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("MemTotal:"))          total     = parseMemKb(line);
                else if (line.startsWith("MemAvailable:")) available = parseMemKb(line);
                if (total > 0 && available > 0) break;
            }
        } catch (IOException ignored) {}
        return new long[]{total, total - available, available};
    }

    public static String getZramMetrics() {
        long diskMb = parseLongSafe(readNode("/sys/block/zram0/disksize"))       / 1024 / 1024;
        long memMb  = parseLongSafe(readNode("/sys/block/zram0/mem_used_total")) / 1024 / 1024;
        long origMb = parseLongSafe(readNode("/sys/block/zram0/orig_data_size")) / 1024 / 1024;
        long compMb = parseLongSafe(readNode("/sys/block/zram0/compr_data_size"))/ 1024 / 1024;
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Swap pool: %d MB  |  In-use: %d MB", diskMb, memMb));
        if (origMb > 0 && compMb > 0 && compMb < origMb) {
            float ratio = (float) origMb / compMb;
            sb.append(String.format("\nCompression: %.1f:1  (%d → %d MB)", ratio, origMb, compMb));
        }
        return sb.toString();
    }

    public static List<AppMemoryInfo> getRunningAppsByMemory(Context ctx) {
        List<AppMemoryInfo> result = new ArrayList<>();
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return result;
        List<ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
        if (processes == null || processes.isEmpty()) return result;

        int limit = Math.min(processes.size(), 30);
        int[] pids = new int[limit];
        for (int i = 0; i < limit; i++) pids[i] = processes.get(i).pid;
        Debug.MemoryInfo[] memInfos;
        try { memInfos = am.getProcessMemoryInfo(pids); }
        catch (Exception e) { return result; }
        if (memInfos == null) return result;

        for (int i = 0; i < limit; i++) {
            if (i >= memInfos.length || memInfos[i] == null) continue;
            ActivityManager.RunningAppProcessInfo proc = processes.get(i);
            if (proc.processName.contains("org.lineageos.settings")) continue;
            AppMemoryInfo info = new AppMemoryInfo();
            info.packageName = proc.processName;
            info.pid         = proc.pid;
            info.memoryMb    = memInfos[i].getTotalPss() / 1024.0;
            if (info.memoryMb > 0.1) result.add(info);
        }
        Collections.sort(result, (a, b) -> Double.compare(b.memoryMb, a.memoryMb));
        return result;
    }

    // ── Storage ───────────────────────────────────────────────────────────────

    /**
     * Returns raw cumulative sector counters for the primary storage device (sda):
     * {sectorsRead, sectorsWritten}. Returns {-1, -1} if unreadable.
     *
     * Stateless by design — see StorageDetailsActivity / KernelManagerFragment
     * for how each caller tracks its own previous-sample delta locally, which
     * avoids the cross-screen contamination bug a shared-state version had.
     *
     * These are also directly usable as "since boot" totals (multiply by 512
     * for bytes) since they're raw kernel counters that only reset on reboot —
     * StorageDetailsActivity's "Total Read/Written" display uses them this way.
     */
    public static long[] getRawDiskSectors() {
        long[] fields = readDiskstatsForDevice("sda");
        return fields != null ? fields : new long[]{-1, -1};
    }

    private static long[] readDiskstatsForDevice(String device) {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/diskstats"))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] tokens = line.trim().split("\\s+");
                if (tokens.length > 10 && tokens[2].equals(device)) {
                    return new long[]{parseLongSafe(tokens[5]), parseLongSafe(tokens[9])};
                }
            }
        } catch (IOException ignored) {}
        return null;
    }

    public static List<PartitionInfo> getPartitionInfo() {
        List<PartitionInfo> result = new ArrayList<>();
        for (String[] entry : PARTITION_MOUNT_LABELS) {
            String path  = entry[0];
            String label = entry[1];
            try {
                StatFs sf        = new StatFs(path);
                long blockSize   = sf.getBlockSizeLong();
                long totalBytes  = sf.getBlockCountLong()      * blockSize;
                long freeBytes   = sf.getAvailableBlocksLong() * blockSize;
                long usedBytes   = totalBytes - freeBytes;
                PartitionInfo p  = new PartitionInfo();
                p.label          = label;
                p.mountPath      = path;
                p.totalMb        = totalBytes / 1024 / 1024;
                p.freeMb         = freeBytes  / 1024 / 1024;
                p.usedMb         = usedBytes  / 1024 / 1024;
                p.usedPercent    = totalBytes > 0 ? (int)(usedBytes * 100 / totalBytes) : 0;
                result.add(p);
            } catch (Exception ignored) {}
        }
        return result;
    }

    public static List<String> getAvailableIoSchedulers() {
        for (String block : STORAGE_BLOCKS) {
            String path = "/sys/block/" + block + "/queue/scheduler";
            if (!new File(path).exists()) continue;
            String raw = readNode(path);
            if (raw.isEmpty()) continue;
            List<String> result = new ArrayList<>();
            for (String token : raw.split("\\s+")) {
                String clean = token.startsWith("[") ? token.substring(1, token.length() - 1) : token;
                if (!clean.isEmpty() && !result.contains(clean)) result.add(clean);
            }
            return result;
        }
        return new ArrayList<>(Collections.singletonList("none"));
    }

    public static String getCurrentIoScheduler() {
        for (String block : STORAGE_BLOCKS) {
            String path = "/sys/block/" + block + "/queue/scheduler";
            if (!new File(path).exists()) continue;
            String raw = readNode(path);
            for (String token : raw.split("\\s+")) {
                if (token.startsWith("[")) return token.substring(1, token.length() - 1);
            }
        }
        return "none";
    }

    public static boolean setIoScheduler(String scheduler) {
        boolean any = false;
        for (String block : STORAGE_BLOCKS) {
            String path = "/sys/block/" + block + "/queue/scheduler";
            if (new File(path).exists() && writeNode(path, scheduler)) any = true;
        }
        return any;
    }

    // ── TCP ───────────────────────────────────────────────────────────────────

    public static List<String> getAvailableTcpCongestion() {
        String line = readNode("/proc/sys/net/ipv4/tcp_available_congestion_control");
        if (line.isEmpty()) return new ArrayList<>(Arrays.asList("cubic", "reno"));
        return new ArrayList<>(Arrays.asList(line.split("\\s+")));
    }

    public static String getCurrentTcpCongestion() {
        String val = readNode("/proc/sys/net/ipv4/tcp_congestion_control");
        return val.isEmpty() ? "cubic" : val;
    }

    public static boolean setTcpCongestion(String algorithm) {
        try {
            SystemProperties.set("persist.vendor.darkmoon.tcp_congestion", algorithm);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed setting TCP congestion property", e);
            return false;
        }
    }

    // ── Battery ───────────────────────────────────────────────────────────────

    public static BatteryMetrics getBatteryMetrics() {
        BatteryMetrics bm      = new BatteryMetrics();
        final String battPath  = "/sys/class/power_supply/battery/";

        long tempRaw = parseLongSafe(readNode(battPath + "temp"));
        bm.tempC = tempRaw / 10.0f;

        bm.cycleCount = (int) parseLongSafe(readNode(battPath + "cycle_count"));

        long rawCurrent  = parseLongSafe(readNode(battPath + "current_now"));
        bm.currentMa     = rawCurrent / 1000.0;

        long rawVoltage  = parseLongSafe(readNode(battPath + "voltage_now"));
        bm.voltageVolts  = rawVoltage / 1000000.0;

        double chargeFull   = parseLongSafe(readNode(battPath + "charge_full"))        / 1000.0;
        double chargeDesign = parseLongSafe(readNode(battPath + "charge_full_design")) / 1000.0;
        if (chargeFull  <= 0) chargeFull  = parseLongSafe(readNode(battPath + "saved_cc")) / 1000.0;
        if (chargeDesign <= 0) chargeDesign = 5000.0;

        bm.realCapacityMah   = chargeFull;
        bm.designCapacityMah = chargeDesign;
        bm.healthPct = (chargeFull > 0 && chargeDesign > 0)
                ? (int) Math.min(100, Math.round((chargeFull / chargeDesign) * 100.0))
                : 100;

        String status = readNode(battPath + "status");
        bm.status = status.isEmpty() ? "Unknown" : status;

        return bm;
    }

    public static int getBatteryPercentage() {
        return (int) parseLongSafe(readNode("/sys/class/power_supply/battery/capacity"));
    }

    // ── Wakeup sources ────────────────────────────────────────────────────────

    /**
     * Reads every entry under /sys/class/wakeup/ — this is the debugfs-free
     * wakeup-source class, available without CONFIG_DEBUG_FS or
     * /sys/kernel/debug/wakeup_sources. Filters out sources that have never
     * activated (totalTimeMs == 0), since with 100+ sources on this
     * platform most are permanently idle and just add noise.
     *
     * Sorted by totalTimeMs descending — the source that's held the device
     * awake longest since boot is almost always the one worth investigating
     * for unexpected battery drain.
     */
    public static List<WakeupSourceInfo> getWakeupSources() {
        List<WakeupSourceInfo> result = new ArrayList<>();
        File wakeupDir = new File("/sys/class/wakeup");
        File[] entries = wakeupDir.listFiles();
        if (entries == null) return result;

        for (File entry : entries) {
            String name = readNode(entry.getPath() + "/name");
            if (name.isEmpty()) continue;

            long totalTimeMs = parseLongSafe(readNode(entry.getPath() + "/total_time_ms"));
            if (totalTimeMs <= 0) continue; // skip sources that never activated

            WakeupSourceInfo info = new WakeupSourceInfo();
            info.name        = name;
            info.totalTimeMs = totalTimeMs;
            info.activeCount = parseLongSafe(readNode(entry.getPath() + "/active_count"));
            info.wakeupCount = parseLongSafe(readNode(entry.getPath() + "/wakeup_count"));
            info.maxTimeMs   = parseLongSafe(readNode(entry.getPath() + "/max_time_ms"));
            result.add(info);
        }

        Collections.sort(result, (a, b) -> Long.compare(b.totalTimeMs, a.totalTimeMs));
        return result;
    }

    /** Device uptime in milliseconds, from /proc/uptime — used to express
     *  each wakeup source's total_time_ms as a percentage of uptime. */
    public static long getUptimeMs() {
        String raw = readNode("/proc/uptime");
        if (raw.isEmpty()) return 0;
        try {
            String[] parts = raw.trim().split("\\s+");
            return (long) (Double.parseDouble(parts[0]) * 1000);
        } catch (Exception e) {
            return 0;
        }
    }

    public static List<AppResourceProfile> getAppResourceProfiles(Context ctx) {
        List<AppResourceProfile> profiles = new ArrayList<>();

        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return profiles;
        List<ActivityManager.RunningAppProcessInfo> runningProcs = am.getRunningAppProcesses();
        if (runningProcs == null) return profiles;

        int limit = Math.min(runningProcs.size(), 30);
        int[] pids = new int[limit];
        for (int i = 0; i < limit; i++) pids[i] = runningProcs.get(i).pid;

        Debug.MemoryInfo[] memInfos;
        try { memInfos = am.getProcessMemoryInfo(pids); }
        catch (Exception e) { return profiles; }
        if (memInfos == null) return profiles;

        BatteryMetrics batt       = getBatteryMetrics();
        double totalDevicePowerMw = Math.abs(batt.currentMa) * batt.voltageVolts;
        boolean usePmicSplit = (totalDevicePowerMw > 50 && totalDevicePowerMw < 15_000)
                               && "Discharging".equalsIgnoreCase(batt.status);

        double totalAppRamMb = 0;
        double[] ramPerApp   = new double[limit];
        for (int i = 0; i < limit; i++) {
            if (i >= memInfos.length || memInfos[i] == null) continue;
            ActivityManager.RunningAppProcessInfo proc = runningProcs.get(i);
            if (proc.processName.contains("org.lineageos.settings")) continue;
            ramPerApp[i]   = memInfos[i].getTotalPss() / 1024.0;
            totalAppRamMb += ramPerApp[i];
        }

        for (int i = 0; i < limit; i++) {
            if (i >= memInfos.length || memInfos[i] == null) continue;
            ActivityManager.RunningAppProcessInfo proc = runningProcs.get(i);
            if (proc.processName.contains("org.lineageos.settings")) continue;
            if (ramPerApp[i] < 10.0) continue;

            AppResourceProfile profile  = new AppResourceProfile();
            profile.processName         = proc.processName;
            profile.packageName         = proc.processName.contains(":")
                    ? proc.processName.split(":")[0] : proc.processName;
            profile.ramUsedMb           = ramPerApp[i];

            if (usePmicSplit && totalAppRamMb > 0) {
                double ramShare           = ramPerApp[i] / totalAppRamMb;
                profile.estimatedDrainMw  = ramShare * totalDevicePowerMw;
            } else {
                profile.estimatedDrainMw  = ramPerApp[i] * 0.15;
            }

            profile.drainCategory = drainCategory(profile.estimatedDrainMw);
            profiles.add(profile);
        }

        Collections.sort(profiles, (a, b) -> Double.compare(b.estimatedDrainMw, a.estimatedDrainMw));
        return profiles;
    }

    private static String drainCategory(double mw) {
        if (mw < 30)   return "Idle";
        if (mw < 120)  return "Light";
        if (mw < 400)  return "Moderate";
        return "Heavy";
    }

    // ── Process manager ───────────────────────────────────────────────────────

    public static List<AppCpuInfo> getRunningAppsByCpu() {
        List<AppCpuInfo> result = new ArrayList<>();
        long totalNow   = readTotalJiffies();
        long totalDelta = totalNow - sLastTotalJiffies;
        sLastTotalJiffies = totalNow;

        File[] entries = new File("/proc").listFiles();
        if (entries == null) return result;

        HashMap<Integer, Long> newSnapshot = new HashMap<>();
        for (File entry : entries) {
            String name = entry.getName();
            if (!isNumeric(name)) continue;
            int pid = Integer.parseInt(name);

            String statLine = readNode("/proc/" + pid + "/stat");
            if (statLine.isEmpty()) continue;
            int commEnd = statLine.lastIndexOf(')');
            if (commEnd < 0) continue;
            String comm   = statLine.substring(statLine.indexOf('(') + 1, commEnd);
            String[] fields = statLine.substring(commEnd + 2).split("\\s+");
            if (fields.length < 13) continue;

            long utime     = parseLongSafe(fields[11]);
            long stime     = parseLongSafe(fields[12]);
            long procTotal = utime + stime;
            newSnapshot.put(pid, procTotal);

            if (!sCpuSnapshotReady) continue;
            Long prev = sPidJiffies.get(pid);
            if (prev == null || totalDelta <= 0) continue;
            long procDelta = procTotal - prev;
            if (procDelta <= 0) continue;
            float pct = (procDelta * 100f) / totalDelta;
            if (pct < 0.01f) continue;
            if (comm.contains("org.lineageos.settings")) continue;

            AppCpuInfo info = new AppCpuInfo();
            String cmdline  = readNode("/proc/" + pid + "/cmdline");
            info.processName = cmdline.isEmpty() ? comm
                    : cmdline.replace('\0', ' ').trim().split(" ")[0];
            info.pid         = pid;
            info.cpuPercentage = pct;
            result.add(info);
        }

        sPidJiffies.clear();
        sPidJiffies.putAll(newSnapshot);
        sCpuSnapshotReady = true;
        Collections.sort(result, (a, b) -> Float.compare(b.cpuPercentage, a.cpuPercentage));
        return result;
    }

    public static List<ProcessEntry> getTaskManagerEntries(Context ctx, double elapsedSecs) {
        List<ProcessEntry> result = new ArrayList<>();
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return result;
        List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
        if (procs == null) return result;

        HashMap<Integer, Float> cpuMap = new HashMap<>();
        for (AppCpuInfo c : getRunningAppsByCpu()) cpuMap.put(c.pid, c.cpuPercentage);
        if (elapsedSecs <= 0) elapsedSecs = 1.0;
        HashSet<Integer> seenUids = new HashSet<>();

        for (ActivityManager.RunningAppProcessInfo proc : procs) {
            if (proc.processName.contains("org.lineageos.settings")) continue;
            ProcessEntry e  = new ProcessEntry();
            e.processName   = proc.processName;
            e.pid           = proc.pid;
            e.uid           = proc.uid;
            e.pkgList       = proc.pkgList;
            e.packageName   = proc.processName.contains(":")
                    ? proc.processName.split(":")[0] : proc.processName;
            e.cpuPercent    = cpuMap.containsKey(proc.pid) ? cpuMap.get(proc.pid) : 0f;

            if (seenUids.add(proc.uid)) {
                long rxNow = TrafficStats.getUidRxBytes(proc.uid);
                long txNow = TrafficStats.getUidTxBytes(proc.uid);
                long[] prev = sUidNetCache.get(proc.uid);
                if (prev != null && rxNow >= 0 && txNow >= 0) {
                    e.rxKb = Math.max(rxNow - prev[0], 0) / elapsedSecs / 1024.0;
                    e.txKb = Math.max(txNow - prev[1], 0) / elapsedSecs / 1024.0;
                }
                if (rxNow >= 0 && txNow >= 0) sUidNetCache.put(proc.uid, new long[]{rxNow, txNow});
            } else {
                for (ProcessEntry existing : result) {
                    if (existing.uid == proc.uid) { e.rxKb = existing.rxKb; e.txKb = existing.txKb; break; }
                }
            }

            e.isFrozen = isPackageFrozen(ctx, e.packageName);
            result.add(e);
        }
        Collections.sort(result, (a, b) -> Float.compare(b.cpuPercent, a.cpuPercent));
        return result;
    }

    public static void enrichWithMemory(Context ctx, List<ProcessEntry> entries) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        int limit = Math.min(entries.size(), 40);
        int[] pids = new int[limit];
        for (int i = 0; i < limit; i++) pids[i] = entries.get(i).pid;
        Debug.MemoryInfo[] memInfos;
        try { memInfos = am.getProcessMemoryInfo(pids); }
        catch (Exception e) { return; }
        if (memInfos == null) return;
        for (int i = 0; i < limit; i++) {
            if (i >= memInfos.length || memInfos[i] == null) continue;
            entries.get(i).ramMb = memInfos[i].getTotalPss() / 1024.0;
        }
    }

    public static void killProcess(Context ctx, ProcessEntry entry) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        String[] targets = (entry.pkgList != null && entry.pkgList.length > 0)
                ? entry.pkgList : new String[]{entry.packageName};
        for (String pkg : targets) {
            if (pkg == null || pkg.isEmpty()) continue;
            try { am.forceStopPackage(pkg); }
            catch (Exception e) {
                try { am.killBackgroundProcesses(pkg); } catch (Exception ignored) {}
            }
        }
    }

    public static boolean freezePackage(Context ctx, String packageName) {
        if (packageName == null || packageName.isEmpty()) return false;
        try {
            ctx.getPackageManager().setApplicationEnabledSetting(packageName,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0);
            return true;
        } catch (Exception e) { Log.e(TAG, "freezePackage failed: " + packageName, e); return false; }
    }

    public static boolean unfreezePackage(Context ctx, String packageName) {
        if (packageName == null || packageName.isEmpty()) return false;
        try {
            ctx.getPackageManager().setApplicationEnabledSetting(packageName,
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, 0);
            return true;
        } catch (Exception e) { Log.e(TAG, "unfreezePackage failed: " + packageName, e); return false; }
    }

    public static boolean isPackageFrozen(Context ctx, String packageName) {
        if (packageName == null || packageName.isEmpty()) return false;
        try {
            int state = ctx.getPackageManager().getApplicationEnabledSetting(packageName);
            return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
        } catch (Exception e) { return false; }
    }

    public static int killBackgroundApps(Context ctx) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return 0;
        List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
        if (procs == null) return 0;
        int killed = 0;
        for (ActivityManager.RunningAppProcessInfo proc : procs) {
            if (proc.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE) continue;
            if (proc.processName.contains("org.lineageos.settings")) continue;
            String[] targets = (proc.pkgList != null && proc.pkgList.length > 0)
                    ? proc.pkgList : new String[]{proc.processName};
            for (String pkg : targets) {
                if (pkg == null || pkg.isEmpty()) continue;
                try { am.killBackgroundProcesses(pkg); killed++; } catch (Exception ignored) {}
            }
        }
        return killed;
    }

    // ── System CPU usage ──────────────────────────────────────────────────────

    public static int getSystemCpuUsage() {
        List<String> lines = readNodeLines("/proc/stat");
        if (lines.isEmpty()) return 0;
        try {
            String[] parts = lines.get(0).trim().split("\\s+");
            long user = parseLongSafe(parts[1]);
            long nice = parseLongSafe(parts[2]);
            long sys  = parseLongSafe(parts[3]);
            long idle = parseLongSafe(parts[4]);
            long iow  = parseLongSafe(parts[5]);
            long irq  = parseLongSafe(parts[6]);
            long sirq = parseLongSafe(parts[7]);
            long total      = user + nice + sys + idle + iow + irq + sirq;
            long totalDelta = total - sLastCpuTime;
            long idleDelta  = idle  - sLastIdleTime;
            sLastCpuTime  = total;
            sLastIdleTime = idle;
            if (totalDelta <= 0) return 0;
            return (int) Math.max(0, Math.min(100, (100 * (totalDelta - idleDelta) / totalDelta)));
        } catch (Exception e) { return 0; }
    }

    // ── Internal helpers ──────────────────────────────────────────────────────

    private static long readTotalJiffies() {
        List<String> lines = readNodeLines("/proc/stat");
        if (lines.isEmpty()) return 1;
        String[] parts = lines.get(0).trim().split("\\s+");
        long total = 0;
        for (int i = 1; i < parts.length; i++) total += parseLongSafe(parts[i]);
        return total > 0 ? total : 1;
    }

    private static double readThermalZoneC(int zone) {
        String raw = readNode("/sys/class/thermal/thermal_zone" + zone + "/temp");
        if (raw.isEmpty()) return 0;
        long rawVal = parseLongSafe(raw);
        if (rawVal <= 0) return 0;
        double tempC = rawVal > 1000 ? rawVal / 1000.0 : rawVal;
        return (tempC > 5 && tempC < 150) ? tempC : 0;
    }

    private static long parseMemKb(String line) {
        try { return Long.parseLong(line.replaceAll("[^0-9]", "").trim()); }
        catch (NumberFormatException e) { return 0L; }
    }

    // ── Public I/O primitives ─────────────────────────────────────────────────

    public static String readNode(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line = br.readLine();
            return line != null ? line.trim() : "";
        } catch (IOException e) { return ""; }
    }

    public static List<String> readNodeLines(String path) {
        List<String> lines = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line;
            while ((line = br.readLine()) != null) lines.add(line);
        } catch (IOException ignored) {}
        return lines;
    }

    public static boolean writeNode(String path, String value) {
        try (FileWriter fw = new FileWriter(path)) {
            fw.write(value); fw.flush(); return true;
        } catch (IOException e) { Log.e(TAG, "writeNode failed: " + path, e); return false; }
    }

    static long parseLongSafe(String s) {
        if (s == null || s.isEmpty()) return 0L;
        try { return Long.parseLong(s.trim()); }
        catch (NumberFormatException e) { return 0L; }
    }

    private static boolean isNumeric(String s) {
        if (s == null || s.isEmpty()) return false;
        for (char c : s.toCharArray()) if (c < '0' || c > '9') return false;
        return true;
    }

    private KernelManagerUtils() {}
}
