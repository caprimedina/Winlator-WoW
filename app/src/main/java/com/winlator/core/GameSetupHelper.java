package com.winlator.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import androidx.preference.PreferenceManager;

import com.winlator.box64.Box64Preset;
import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.container.Drive;
import com.winlator.container.GraphicsDrivers;
import com.winlator.container.Shortcut;
import com.winlator.win32.PEParser;

import java.io.FileOutputStream;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.Executors;

public abstract class GameSetupHelper {
    public static class DetectedGame {
        public final String displayName;
        public final File exeFile;
        public final boolean isWoW;

        public DetectedGame(String displayName, File exeFile, boolean isWoW) {
            this.displayName = displayName;
            this.exeFile = exeFile;
            this.isWoW = isWoW;
        }
    }

    private static final String[] IGNORED_EXE_SUBSTRINGS = {
        "unins", "vcredist", "dxsetup", "directx", "crash", "repair",
        "updater", "wowerror", "backgrounddownloader", "blizzarderror",
        "setup", "install", "redist", "dotnet", "helper", "launcherupdate"
    };

    private static final String[] PRIORITY_DIRS = {
        "Games", "WoW", "World of Warcraft", "Download", "Downloads", "Documents", "Juegos"
    };

    public static void scanForGamesAsync(Callback<ArrayList<DetectedGame>> callback) {
        Handler mainHandler = new Handler(Looper.getMainLooper());
        Executors.newSingleThreadExecutor().execute(() -> {
            ArrayList<DetectedGame> results = scanForGames();
            mainHandler.post(() -> callback.call(results));
        });
    }

    public static ArrayList<DetectedGame> scanForGames() {
        ArrayList<DetectedGame> results = new ArrayList<>();
        HashSet<String> seenPaths = new HashSet<>();

        File storageRoot = Environment.getExternalStorageDirectory();
        if (storageRoot == null || !storageRoot.isDirectory()) return results;

        for (String name : PRIORITY_DIRS) {
            File dir = new File(storageRoot, name);
            if (dir.isDirectory()) {
                scanDirectory(dir, 0, 3, results, seenPaths);
            }
        }

        File[] topEntries = storageRoot.listFiles();
        if (topEntries != null) {
            for (File f : topEntries) {
                if (!f.isDirectory()) continue;
                String fn = f.getName();
                if (fn.startsWith(".") || fn.equalsIgnoreCase("Android") ||
                    fn.equalsIgnoreCase("DCIM") || fn.equalsIgnoreCase("Pictures") ||
                    fn.equalsIgnoreCase("Music") || fn.equalsIgnoreCase("Movies") ||
                    fn.equalsIgnoreCase("Notifications") || fn.equalsIgnoreCase("Ringtones") ||
                    fn.equalsIgnoreCase("Alarms") || fn.equalsIgnoreCase("Podcasts")) {
                    continue;
                }
                scanDirectory(f, 0, 2, results, seenPaths);
            }
        }

        Collections.sort(results, (a, b) -> {
            int cmp = Boolean.compare(b.isWoW, a.isWoW);
            if (cmp != 0) return cmp;
            return a.displayName.compareToIgnoreCase(b.displayName);
        });

        return results;
    }

    private static void scanDirectory(File dir, int depth, int maxDepth, ArrayList<DetectedGame> out, HashSet<String> seen) {
        if (dir == null || depth > maxDepth) return;
        File[] files = dir.listFiles();
        if (files == null) return;

        for (File f : files) {
            String name = f.getName();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (depth < maxDepth && !name.equalsIgnoreCase("Data") && !name.equalsIgnoreCase("Interface") &&
                    !name.equalsIgnoreCase("Cache") && !name.equalsIgnoreCase("WTF") && !name.equalsIgnoreCase("Logs")) {
                    scanDirectory(f, depth + 1, maxDepth, out, seen);
                }
            }
            else if (name.toLowerCase(Locale.ENGLISH).endsWith(".exe")) {
                String lower = name.toLowerCase(Locale.ENGLISH);
                if (shouldIgnoreExe(lower)) continue;

                String absPath = f.getAbsolutePath();
                if (seen.contains(absPath)) continue;

                boolean isWoW = lower.equals("wow.exe") || lower.equals("wow-64.exe") ||
                                lower.equals("world of warcraft.exe") ||
                                (lower.equals("run.exe") && isLikelyWoWFolder(dir));

                if (!isWoW && depth == 0 && f.length() < 200 * 1024) continue;

                seen.add(absPath);
                String displayName = buildDisplayName(f, dir, isWoW);
                out.add(new DetectedGame(displayName, f, isWoW));
            }
        }
    }

    private static boolean isLikelyWoWFolder(File dir) {
        File dataDir = new File(dir, "Data");
        File wowExe = new File(dir, "Wow.exe");
        return wowExe.isFile() || (dataDir.isDirectory() && new File(dir, "WTF").isDirectory());
    }

    private static boolean shouldIgnoreExe(String lowerName) {
        for (String bad : IGNORED_EXE_SUBSTRINGS) {
            if (lowerName.contains(bad)) return true;
        }
        return false;
    }

    private static String buildDisplayName(File exeFile, File parentDir, boolean isWoW) {
        String folderName = parentDir != null ? parentDir.getName() : "";
        String baseExe = FileUtils.getBasename(exeFile.getPath());
        if (isWoW) {
            if (!folderName.isEmpty() && (folderName.toLowerCase(Locale.ENGLISH).contains("wow") ||
                folderName.toLowerCase(Locale.ENGLISH).contains("warcraft"))) {
                return folderName;
            }
            return "World of Warcraft";
        }
        if (!folderName.isEmpty() && baseExe.length() <= 4) {
            return folderName + " (" + baseExe + ")";
        }
        return baseExe;
    }

    public static void ensureContainerAndShortcutAsync(Context context, DetectedGame game, Callback<Shortcut> callback) {
        if (game == null || game.exeFile == null || !game.exeFile.isFile()) {
            callback.call(null);
            return;
        }

        ContainerManager manager = new ContainerManager(context);
        String targetAbs = game.exeFile.getAbsolutePath();

        // Reuse existing valid shortcut pointing to the same game exe
        for (Shortcut existing : manager.loadShortcuts(null)) {
            if (existing != null && existing.file != null && existing.file.isFile()) {
                String savedUnix = existing.getExtra("unixPath");
                if (savedUnix.isEmpty() && !existing.path.isEmpty()) {
                    savedUnix = WineUtils.dosToUnixPath(existing.path, existing.container);
                }
                if (savedUnix != null && !savedUnix.isEmpty() &&
                    new File(savedUnix).getAbsolutePath().equalsIgnoreCase(targetAbs)) {
                    ensureGameDriveAndRepairShortcut(existing, game.exeFile);
                    callback.call(existing);
                    return;
                }
            }
        }

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String safeName = StringUtils.clearReservedChars(game.displayName).trim();
        if (safeName.isEmpty()) safeName = game.isWoW ? "World of Warcraft" : "Game";

        File gameDir = game.exeFile.getParentFile();
        String drives = buildDrivesForGame(gameDir);
        String defaultDrivers = GraphicsDrivers.getDefaultDriver(context);
        String defaultBox64 = prefs.getString("box64_preset", Box64Preset.DEFAULT);
        String cpuList = Container.getFallbackCPUList();

        JSONObject data = new JSONObject();
        try {
            data.put("name", safeName);
            data.put("screenSize", "native");
            data.put("envVars", Container.DEFAULT_ENV_VARS);
            data.put("cpuList", cpuList);
            data.put("cpuListWoW64", cpuList);
            data.put("graphicsDriver", defaultDrivers);
            data.put("graphicsDriverConfig", "");
            data.put("dxwrapper", Container.DEFAULT_DXWRAPPER);
            data.put("dxwrapperConfig", "");
            data.put("audioDriver", Container.DEFAULT_AUDIO_DRIVER);
            data.put("audioDriverConfig", "");
            data.put("wincomponents", Container.DEFAULT_WINCOMPONENTS);
            data.put("drives", drives);
            data.put("hudMode", 0);
            data.put("startupSelection", Container.STARTUP_SELECTION_ESSENTIAL);
            data.put("box64Preset", defaultBox64);
            data.put("desktopTheme", WineThemeManager.DEFAULT_DESKTOP_THEME);
        }
        catch (JSONException e) {
            callback.call(null);
            return;
        }

        final String finalSafeName = safeName;
        final File finalExeFile = game.exeFile;
        manager.createContainerAsync(data, (container) -> {
            if (container == null) {
                callback.call(null);
                return;
            }
            applyDefaultWineRegistry(container);
            WineUtils.createDosdevicesSymlinks(container, true);
            Shortcut shortcut = createShortcutFile(container, finalSafeName, finalExeFile);
            callback.call(shortcut);
        });
    }

    private static String buildDrivesForGame(File gameDir) {
        String drives = Container.DEFAULT_DRIVES;
        if (gameDir == null) return drives;

        String dirAbs = gameDir.getAbsolutePath();
        String downloads = AppUtils.DIRECTORY_DOWNLOADS;
        String internal = AppUtils.INTERNAL_STORAGE;

        if (!dirAbs.startsWith(downloads) && !dirAbs.startsWith(internal)) {
            drives = drives + "G:" + dirAbs;
        }
        return drives;
    }

    private static void applyDefaultWineRegistry(Container container) {
        File userRegFile = new File(container.getRootDir(), ".wine/user.reg");
        if (!userRegFile.isFile()) return;
        try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
            registryEditor.setDwordValue("Control Panel\\Desktop", "LogPixels", 96);
            registryEditor.setStringValue("Software\\Wine\\DirectInput", "MouseWarpOverride", "enable");
            registryEditor.setStringValue("Software\\Wine\\Direct3D", "shader_backend", "glsl");
            registryEditor.setStringValue("Software\\Wine\\Direct3D", "UseGLSL", "enabled");
        }
        catch (Exception ignored) {}
    }

    public static void ensureGameDriveAndRepairShortcut(Shortcut shortcut, File exeFile) {
        if (shortcut == null || shortcut.container == null || exeFile == null) return;
        Container container = shortcut.container;
        String dosPath = computeDosPath(container, exeFile);
        if (dosPath == null) {
            File gameDir = exeFile.getParentFile();
            if (gameDir != null) {
                String drives = container.getDrives();
                drives = drives + "G:" + gameDir.getAbsolutePath();
                container.setDrives(drives);
                container.saveData();
                WineUtils.createDosdevicesSymlinks(container, true);
                dosPath = "G:\\" + exeFile.getName();
            }
        }
        if (dosPath != null) {
            shortcut.putExtra("dosPath", dosPath);
            shortcut.putExtra("unixPath", exeFile.getAbsolutePath());
            shortcut.saveData();
        }
        if (shortcut.icon == null && exeFile.isFile()) {
            ensureShortcutIconFromExe(shortcut, exeFile);
        }
    }

    public static void ensureShortcutIconFromExe(Shortcut shortcut, File exeFile) {
        if (shortcut == null || shortcut.container == null || shortcut.file == null || exeFile == null || !exeFile.isFile()) return;
        String iconName = StringUtils.clearReservedChars(shortcut.name).trim();
        if (iconName.isEmpty()) iconName = "game_icon";
        if (!saveExeIcon(shortcut.container, iconName, exeFile)) return;

        ArrayList<String> lines = new ArrayList<>();
        boolean iconUpdated = false;
        boolean inDesktopEntry = false;
        for (String line : FileUtils.readLines(shortcut.file, true)) {
            if (line.startsWith("[")) {
                if (inDesktopEntry && !iconUpdated) {
                    lines.add("Icon=" + iconName);
                    iconUpdated = true;
                }
                inDesktopEntry = line.equals("[Desktop Entry]");
            }
            if (inDesktopEntry && line.startsWith("Icon=")) {
                lines.add("Icon=" + iconName);
                iconUpdated = true;
                continue;
            }
            lines.add(line);
        }
        if (inDesktopEntry && !iconUpdated) {
            lines.add("Icon=" + iconName);
        }
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append('\n');
        FileUtils.writeString(shortcut.file, sb.toString());
    }

    private static boolean saveExeIcon(Container container, String iconName, File exeFile) {
        try {
            Bitmap bmp = PEParser.extractIcon(exeFile);
            if (bmp == null) return false;
            File iconsDir = container.getIconsDir(128);
            if (!iconsDir.isDirectory() && !iconsDir.mkdirs()) return false;
            File outFile = new File(iconsDir, iconName + ".png");
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
            }
            return outFile.isFile() && outFile.length() > 0;
        }
        catch (Exception e) {
            return false;
        }
    }

    public static void repairShortcutIfNeeded(Shortcut shortcut) {
        if (shortcut == null || shortcut.container == null) return;
        String savedUnix = shortcut.getExtra("unixPath");
        if (!savedUnix.isEmpty()) {
            File f = new File(savedUnix);
            if (f.isFile()) {
                ensureGameDriveAndRepairShortcut(shortcut, f);
            }
            return;
        }
        // Repair broken quoted path left by older versions
        if (shortcut.path != null && shortcut.path.contains("\"")) {
            String cleaned = shortcut.path.replace("\"", "").trim();
            shortcut.putExtra("dosPath", cleaned);
            shortcut.saveData();
        }
        if (shortcut.icon == null && shortcut.path != null && !shortcut.path.isEmpty()) {
            String unix = WineUtils.dosToUnixPath(shortcut.path, shortcut.container);
            if (unix != null && !unix.isEmpty()) {
                File f = new File(unix);
                if (f.isFile()) {
                    ensureShortcutIconFromExe(shortcut, f);
                }
            }
        }
    }

    private static String computeDosPath(Container container, File exeFile) {
        String abs = exeFile.getAbsolutePath();
        for (Drive drive : container.drivesIterator()) {
            if (drive.path != null && !drive.path.isEmpty() && abs.startsWith(drive.path)) {
                String rel = abs.substring(drive.path.length()).replace('/', '\\');
                if (!rel.startsWith("\\")) rel = "\\" + rel;
                return drive.letter + ":" + rel;
            }
        }
        return null;
    }

    private static Shortcut createShortcutFile(Container container, String name, File exeFile) {
        File desktopDir = new File(container.getUserDir(), "Desktop");
        if (!desktopDir.isDirectory()) desktopDir.mkdirs();

        String dosPath = computeDosPath(container, exeFile);
        if (dosPath == null) {
            File gameDir = exeFile.getParentFile();
            if (gameDir != null) {
                container.setDrives(container.getDrives() + "G:" + gameDir.getAbsolutePath());
                container.saveData();
                WineUtils.createDosdevicesSymlinks(container, true);
            }
            dosPath = "G:\\" + exeFile.getName();
        }

        String fileName = StringUtils.clearReservedChars(name).trim() + ".desktop";
        File desktopFile = new File(desktopDir, fileName);

        String iconName = StringUtils.clearReservedChars(name).trim();
        if (iconName.isEmpty()) iconName = "game_icon";
        boolean hasIcon = saveExeIcon(container, iconName, exeFile);

        String wmClass = exeFile.getName().toLowerCase(Locale.ENGLISH);
        String content = "[Desktop Entry]\n"
            + "Name=" + name + "\n"
            + "Exec=env WINEPREFIX=\"/home/xuser/.wine\" wine " + dosPath + "\n"
            + "Type=Application\n"
            + "StartupNotify=true\n"
            + "Icon=" + (hasIcon ? iconName : "") + "\n"
            + "StartupWMClass=" + wmClass + "\n"
            + "\n[Extra Data]\n"
            + "forceFullscreen=1\n"
            + "dosPath=" + dosPath + "\n"
            + "unixPath=" + exeFile.getAbsolutePath() + "\n";

        FileUtils.writeString(desktopFile, content);
        return new Shortcut(container, desktopFile);
    }

    public static File resolveGameDir(Shortcut shortcut) {
        if (shortcut == null || shortcut.container == null) return null;
        String unix = shortcut.getExtra("unixPath");
        if (unix.isEmpty() && shortcut.path != null && !shortcut.path.isEmpty()) {
            unix = WineUtils.dosToUnixPath(shortcut.path, shortcut.container);
        }
        if (unix == null || unix.isEmpty()) return null;
        File exe = new File(unix);
        if (exe.isDirectory()) return exe;
        return exe.getParentFile();
    }

    public static boolean isWoWGame(Shortcut shortcut) {
        File dir = resolveGameDir(shortcut);
        if (dir == null || !dir.isDirectory()) return false;
        if (new File(dir, "Wow.exe").isFile() || new File(dir, "Wow-64.exe").isFile()) return true;
        if (new File(dir, "Data").isDirectory() && (new File(dir, "WTF").isDirectory() || findRealmlistFile(dir) != null)) {
            return true;
        }
        String name = shortcut.name != null ? shortcut.name.toLowerCase(Locale.ENGLISH) : "";
        return (name.contains("wow") || name.contains("warcraft")) && new File(dir, "Data").isDirectory();
    }

    public static ArrayList<File> findAllRealmlistFiles(File gameDir) {
        ArrayList<File> found = new ArrayList<>();
        if (gameDir == null || !gameDir.isDirectory()) return found;

        File dataDir = new File(gameDir, "Data");
        if (dataDir.isDirectory()) {
            File[] subDirs = dataDir.listFiles();
            if (subDirs != null) {
                for (File sub : subDirs) {
                    if (sub.isDirectory()) {
                        File rl = new File(sub, "realmlist.wtf");
                        if (rl.isFile()) found.add(rl);
                    }
                }
            }
        }

        File rootRl = new File(gameDir, "realmlist.wtf");
        if (rootRl.isFile()) found.add(rootRl);
        return found;
    }

    public static File findRealmlistFile(File gameDir) {
        ArrayList<File> files = findAllRealmlistFiles(gameDir);
        return files.isEmpty() ? null : files.get(0);
    }

    public static String readRealmlist(File gameDir) {
        File rl = findRealmlistFile(gameDir);
        if (rl == null) return "";
        for (String line : FileUtils.readLines(rl, true)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) continue;
            if (trimmed.toLowerCase(Locale.ENGLISH).startsWith("set realmlist ")) {
                return trimmed.substring("set realmlist ".length()).trim();
            }
        }
        return "";
    }

    public static boolean writeRealmlist(File gameDir, String rawAddress) {
        if (gameDir == null || !gameDir.isDirectory()) return false;
        String address = rawAddress != null ? rawAddress.trim() : "";
        if (address.isEmpty()) return false;
        if (address.toLowerCase(Locale.ENGLISH).startsWith("set realmlist ")) {
            address = address.substring("set realmlist ".length()).trim();
        }
        if (address.isEmpty()) return false;

        ArrayList<File> targets = findAllRealmlistFiles(gameDir);
        if (targets.isEmpty()) {
            File fallback = new File(gameDir, "realmlist.wtf");
            File dataDir = new File(gameDir, "Data");
            if (dataDir.isDirectory()) {
                File[] subDirs = dataDir.listFiles();
                if (subDirs != null) {
                    for (File sub : subDirs) {
                        if (sub.isDirectory() && sub.getName().matches("[a-z]{2}[A-Z]{2}")) {
                            fallback = new File(sub, "realmlist.wtf");
                            break;
                        }
                    }
                }
            }
            targets.add(fallback);
        }

        String targetLine = "set realmlist " + address;
        boolean ok = false;
        for (File rl : targets) {
            ArrayList<String> lines = new ArrayList<>();
            boolean replaced = false;
            if (rl.isFile()) {
                for (String line : FileUtils.readLines(rl, true)) {
                    String trimmed = line.trim();
                    if (trimmed.toLowerCase(Locale.ENGLISH).startsWith("set realmlist ")) {
                        if (!replaced) {
                            lines.add(targetLine);
                            replaced = true;
                        }
                    }
                    else {
                        lines.add(line);
                    }
                }
            }
            if (!replaced) lines.add(targetLine);

            StringBuilder sb = new StringBuilder();
            for (String l : lines) sb.append(l).append("\r\n");
            if (FileUtils.writeString(rl, sb.toString())) ok = true;
        }

        // Also sync SET realmList in WTF/Config.wtf (used by WotLK 3.3.5a clients)
        File wtfDir = new File(gameDir, "WTF");
        File configFile = new File(wtfDir, "Config.wtf");
        if (configFile.isFile()) {
            ArrayList<String> cfgLines = new ArrayList<>();
            for (String line : FileUtils.readLines(configFile, true)) cfgLines.add(line);
            setConfigCvar(cfgLines, "realmList", address, true);
            StringBuilder cfgSb = new StringBuilder();
            for (String l : cfgLines) cfgSb.append(l).append("\r\n");
            FileUtils.writeString(configFile, cfgSb.toString());
        }
        return ok;
    }

    public static String resolveTargetResolution(String screenSize) {
        if (screenSize == null || screenSize.trim().isEmpty()) {
            return Container.DEFAULT_SCREEN_SIZE;
        }
        String trimmed = screenSize.trim();
        if (trimmed.equalsIgnoreCase("native") || trimmed.equalsIgnoreCase("nativa")) {
            return "1200x540";
        }
        if (trimmed.matches("\\d+x\\d+")) {
            return trimmed;
        }
        return Container.DEFAULT_SCREEN_SIZE;
    }

    public static boolean syncWoWConfigResolution(Shortcut shortcut, String screenSize) {
        if (!isWoWGame(shortcut)) return false;
        File gameDir = resolveGameDir(shortcut);
        if (gameDir == null) return false;

        String res = resolveTargetResolution(screenSize);
        File wtfDir = new File(gameDir, "WTF");
        if (!wtfDir.isDirectory() && !wtfDir.mkdirs()) return false;

        File configFile = new File(wtfDir, "Config.wtf");
        ArrayList<String> lines = new ArrayList<>();
        if (configFile.isFile()) {
            for (String line : FileUtils.readLines(configFile, true)) {
                lines.add(line);
            }
        }

        // Force container resolution (1200x540 in native mode) using borderless maximized window
        // and mark hardware/video options as already initialized so WoW 3.3.5a never resets to 800x600.
        setConfigCvar(lines, "gxResolution", res, true);
        setConfigCvar(lines, "gxWindow", "1", true);
        setConfigCvar(lines, "gxMaximize", "1", true);
        setConfigCvar(lines, "gxAspect", "1", true);
        setConfigCvar(lines, "hwDetect", "0", true);
        setConfigCvar(lines, "videoOptionsVersion", "3", true);
        setConfigCvar(lines, "gxRefresh", "60", false);
        setConfigCvar(lines, "gxMultisampleQuality", "0.000000", false);
        setConfigCvar(lines, "gxFixLag", "0", false);
        setConfigCvar(lines, "gxTextureCacheSize", "256", false);
        setConfigCvar(lines, "Sound_NumChannels", "32", false);
        setConfigCvar(lines, "movie", "0", true);
        setConfigCvar(lines, "playIntroMovie", "4", true);
        setConfigCvar(lines, "readTOS", "1", false);
        setConfigCvar(lines, "readEULA", "1", false);
        setConfigCvar(lines, "readTerminationWithoutNotice", "1", false);
        setConfigCvar(lines, "readScanning", "1", false);
        setConfigCvar(lines, "readContest", "1", false);

        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append("\r\n");
        return FileUtils.writeString(configFile, sb.toString());
    }

    private static void setConfigCvar(ArrayList<String> lines, String key, String value, boolean overwriteExisting) {
        String prefix = "set " + key.toLowerCase(Locale.ENGLISH) + " ";
        String formatted = "SET " + key + " \"" + value + "\"";
        for (int i = 0; i < lines.size(); i++) {
            String trimmed = lines.get(i).trim().toLowerCase(Locale.ENGLISH);
            if (trimmed.startsWith(prefix)) {
                if (overwriteExisting) {
                    lines.set(i, formatted);
                }
                return;
            }
        }
        lines.add(formatted);
    }

    // ---- Fast Login (vx ServerList inside Interface/*.lua) ----

    public static class VxAccount {
        public String login;
        public String password;

        public VxAccount(String login, String password) {
            this.login = login != null ? login : "";
            this.password = password != null ? password : "";
        }
    }

    public static class VxServer {
        public final String host;
        public final String description;
        public final ArrayList<VxAccount> accounts = new ArrayList<>();

        public VxServer(String host, String description) {
            this.host = host != null ? host : "";
            this.description = description != null ? description : "";
        }

        public String getDisplayLabel() {
            if (!description.isEmpty() && !description.equalsIgnoreCase(host)) {
                return description + "  (" + host + ")";
            }
            return host;
        }
    }

    public static File findVxLoginFile(File gameDir) {
        if (gameDir == null || !gameDir.isDirectory()) return null;
        File ifaceDir = new File(gameDir, "Interface");
        if (!ifaceDir.isDirectory()) return null;
        return searchVxLua(ifaceDir, 0, 4);
    }

    private static File searchVxLua(File dir, int depth, int maxDepth) {
        if (dir == null || depth > maxDepth) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (f.isFile() && f.getName().toLowerCase(Locale.ENGLISH).endsWith(".lua") && f.length() > 100 && f.length() < 512 * 1024) {
                String text = FileUtils.readString(f);
                if (text != null && text.contains("[\"ServerList\"]") && text.contains("[\"AccountList\"]")) {
                    return f;
                }
            }
        }
        for (File f : files) {
            if (f.isDirectory() && !f.getName().equalsIgnoreCase("AddOns")) {
                File found = searchVxLua(f, depth + 1, maxDepth);
                if (found != null) return found;
            }
        }
        return null;
    }

    public static ArrayList<VxServer> parseVxServers(File gameDir) {
        ArrayList<VxServer> servers = new ArrayList<>();
        File vxFile = findVxLoginFile(gameDir);
        if (vxFile == null) return servers;
        String text = FileUtils.readString(vxFile);
        if (text == null) return servers;

        int listIdx = text.indexOf("[\"ServerList\"]");
        if (listIdx == -1) return servers;
        int searchFrom = listIdx;

        while (true) {
            int hostKeyIdx = text.indexOf("[\"Host\"]", searchFrom);
            if (hostKeyIdx == -1) break;
            int nextHostIdx = text.indexOf("[\"Host\"]", hostKeyIdx + 8);
            int sceneIdx = text.indexOf("[\"SceneList\"]", hostKeyIdx + 8);
            int sectionEnd = text.length();
            if (nextHostIdx != -1) sectionEnd = Math.min(sectionEnd, nextHostIdx);
            if (sceneIdx != -1) sectionEnd = Math.min(sectionEnd, sceneIdx);

            String section = text.substring(hostKeyIdx, sectionEnd);
            String host = extractLuaStringField(section, "Host");
            if (!host.isEmpty()) {
                String desc = extractLuaStringField(section, "Description");
                VxServer server = new VxServer(host, desc);

                int accListIdx = section.indexOf("[\"AccountList\"]");
                if (accListIdx != -1) {
                    int accBrace = section.indexOf('{', accListIdx);
                    int accClose = findMatchingBrace(section, accBrace);
                    if (accBrace != -1 && accClose != -1) {
                        String accBody = section.substring(accBrace + 1, accClose);
                        int pos = 0;
                        while (true) {
                            int loginKey = accBody.indexOf("[\"Login\"]", pos);
                            if (loginKey == -1) break;
                            int nextLogin = accBody.indexOf("[\"Login\"]", loginKey + 9);
                            int chunkEnd = nextLogin != -1 ? nextLogin : accBody.length();
                            String chunk = accBody.substring(loginKey, chunkEnd);
                            String login = extractLuaStringField(chunk, "Login");
                            String pass = extractLuaStringField(chunk, "Password");
                            server.accounts.add(new VxAccount(login, pass));
                            pos = chunkEnd;
                        }
                    }
                }
                servers.add(server);
            }

            if (nextHostIdx == -1) break;
            searchFrom = nextHostIdx;
        }
        return servers;
    }

    public static String[] readVxAccountForHost(File gameDir, String host) {
        String[] result = new String[]{"", ""};
        if (host == null || host.trim().isEmpty()) return result;
        for (VxServer s : parseVxServers(gameDir)) {
            if (s.host.equalsIgnoreCase(host.trim())) {
                if (!s.accounts.isEmpty()) {
                    result[0] = s.accounts.get(0).login;
                    result[1] = s.accounts.get(0).password;
                }
                return result;
            }
        }
        return result;
    }

    public static boolean writeVxServerAndAccount(File gameDir, String rawHost, String login, String password) {
        ArrayList<VxAccount> list = new ArrayList<>();
        list.add(new VxAccount(login, password));
        return writeVxServerAccounts(gameDir, rawHost, list);
    }

    public static boolean writeVxServerAccounts(File gameDir, String rawHost, ArrayList<VxAccount> accounts) {
        if (gameDir == null || !gameDir.isDirectory()) return false;
        String host = rawHost != null ? rawHost.trim() : "";
        if (host.toLowerCase(Locale.ENGLISH).startsWith("set realmlist ")) {
            host = host.substring("set realmlist ".length()).trim();
        }
        if (host.isEmpty()) return false;

        File vxFile = findVxLoginFile(gameDir);
        if (vxFile == null) return false;
        String text = FileUtils.readString(vxFile);
        if (text == null) return false;

        ArrayList<VxAccount> finalAccounts = accounts != null ? accounts : new ArrayList<>();
        if (finalAccounts.isEmpty()) {
            finalAccounts.add(new VxAccount("", ""));
        }

        StringBuilder accBlock = new StringBuilder();
        accBlock.append("{\r\n");
        for (VxAccount acc : finalAccounts) {
            accBlock.append("\t\t\t\t-- server account\r\n");
            accBlock.append("\t\t\t\t{\r\n");
            accBlock.append("\t\t\t\t[\"Login\"] = \"").append(escapeLua(acc.login != null ? acc.login.trim() : "")).append("\",\r\n");
            accBlock.append("\t\t\t\t[\"Password\"] = \"").append(escapeLua(acc.password != null ? acc.password : "")).append("\",\r\n");
            accBlock.append("\t\t\t\t},\r\n");
        }
        accBlock.append("\t\t\t\t-- end of server accountlist\r\n\t\t\t}");

        String safeHost = escapeLua(host);
        String hostMarker = "[\"Host\"] = \"" + safeHost + "\"";
        int hostIdx = indexOfIgnoreCase(text, hostMarker);
        if (hostIdx != -1) {
            int nextServer = text.indexOf("[\"Host\"]", hostIdx + hostMarker.length());
            int sceneIdx = text.indexOf("[\"SceneList\"]", hostIdx + hostMarker.length());
            int sectionEnd = text.length();
            if (nextServer != -1) sectionEnd = Math.min(sectionEnd, nextServer);
            if (sceneIdx != -1) sectionEnd = Math.min(sectionEnd, sceneIdx);

            String section = text.substring(hostIdx, sectionEnd);
            int accListIdx = section.indexOf("[\"AccountList\"]");
            if (accListIdx != -1) {
                int accBrace = section.indexOf('{', accListIdx);
                int accClose = findMatchingBrace(section, accBrace);
                if (accBrace != -1 && accClose != -1) {
                    String updatedSection = section.substring(0, accBrace) + accBlock.toString() + section.substring(accClose + 1);
                    String updated = text.substring(0, hostIdx) + updatedSection + text.substring(sectionEnd);
                    return FileUtils.writeString(vxFile, updated);
                }
            }
            // Fallback: replace first Login/Password
            VxAccount first = finalAccounts.get(0);
            section = replaceFirstLuaStringField(section, "Login", escapeLua(first.login.trim()));
            section = replaceFirstLuaStringField(section, "Password", escapeLua(first.password));
            String updated = text.substring(0, hostIdx) + section + text.substring(sectionEnd);
            return FileUtils.writeString(vxFile, updated);
        }

        // Host not found in ServerList -> insert a new server block right after ["ServerList"] = {
        int listIdx = text.indexOf("[\"ServerList\"]");
        if (listIdx == -1) return false;
        int braceIdx = text.indexOf('{', listIdx);
        if (braceIdx == -1) return false;

        String desc = host.contains(".") ? host.substring(0, host.indexOf('.')) : host;
        if (!desc.isEmpty()) {
            desc = desc.substring(0, 1).toUpperCase(Locale.ENGLISH) + desc.substring(1);
        }

        String newEntry = "\r\n\t\t-- server\r\n"
            + "\t\t{\r\n"
            + "\t\t\t[\"Host\"] = \"" + safeHost + "\",\r\n"
            + "\t\t\t[\"Portal\"] = \"es\",\r\n"
            + "\t\t\t[\"Description\"] = \"" + escapeLua(desc) + "\",\r\n"
            + "\t\t\t[\"HomePage\"] = \"\",\r\n"
            + "\t\t\t[\"ManageAccount\"] = \"\",\r\n"
            + "\t\t\t[\"AccountList\"] = " + accBlock.toString() + ",\r\n"
            + "\t\t},";

        String updated = text.substring(0, braceIdx + 1) + newEntry + text.substring(braceIdx + 1);
        return FileUtils.writeString(vxFile, updated);
    }

    private static int findMatchingBrace(String s, int openIdx) {
        if (openIdx == -1 || openIdx >= s.length()) return -1;
        int depth = 0;
        boolean inString = false;
        for (int i = openIdx; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) {
                inString = !inString;
            }
            else if (!inString) {
                if (c == '{') depth++;
                else if (c == '}') {
                    depth--;
                    if (depth == 0) return i;
                }
            }
        }
        return -1;
    }

    private static int indexOfIgnoreCase(String haystack, String needle) {
        return haystack.toLowerCase(Locale.ENGLISH).indexOf(needle.toLowerCase(Locale.ENGLISH));
    }

    private static String escapeLua(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String extractLuaStringField(String section, String field) {
        String key = "[\"" + field + "\"]";
        int k = section.indexOf(key);
        if (k == -1) return "";
        int eq = section.indexOf('=', k + key.length());
        if (eq == -1) return "";
        int q1 = section.indexOf('"', eq + 1);
        if (q1 == -1) return "";
        int q2 = section.indexOf('"', q1 + 1);
        if (q2 == -1) return "";
        return section.substring(q1 + 1, q2);
    }

    private static String replaceFirstLuaStringField(String section, String field, String newVal) {
        String key = "[\"" + field + "\"]";
        int k = section.indexOf(key);
        if (k == -1) return section;
        int eq = section.indexOf('=', k + key.length());
        if (eq == -1) return section;
        int q1 = section.indexOf('"', eq + 1);
        if (q1 == -1) return section;
        int q2 = section.indexOf('"', q1 + 1);
        if (q2 == -1) return section;
        return section.substring(0, q1 + 1) + newVal + section.substring(q2);
    }
}
