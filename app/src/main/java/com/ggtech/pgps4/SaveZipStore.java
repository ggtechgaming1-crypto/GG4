package com.ggtech.pgps4;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.zip.*;

/** Bounded PS4 save archive interchange. Call mutating methods under SaveTransferGate. */
public final class SaveZipStore {
    private static final String GG = "gg4-saves-v1";
    private static final String SFO = "sce_sys/param.sfo";
    private static final long MAX_BYTES = 1024L * 1024 * 1024;
    private static final int MAX_ENTRIES = 20_000;
    private static final int MAX_MANIFEST = 8 * 1024 * 1024;
    private static final int MAX_METADATA = 1024 * 1024;
    private static final Pattern PROFILE = Pattern.compile("[0-9]{1,10}");
    private static final Pattern TITLE = Pattern.compile("CUSA[0-9]{5}");
    private static final Pattern SLOT = Pattern.compile("[A-Za-z0-9_ .-]{1,32}");
    private static final Set<File> LIVE_PREVIEWS = ConcurrentHashMap.newKeySet();
    private final File files;
    private final File home;

    public SaveZipStore(File filesDir) {
        files = filesDir;
        home = new File(files, "runtime/user/home");
    }

    private File workRoot() { return new File(files, ".gg4-save-transfers"); }

    public static final class Slot {
        public final String profile, title, name;
        public final boolean replaces;
        private Slot(String profile, String title, String name, boolean replaces) {
            this.profile = profile; this.title = title; this.name = name; this.replaces = replaces;
        }
        private String key() { return profile + "/" + title + "/" + name; }
        private File resolve(File root) {
            return new File(root, profile + "/savedata/" + title + "/" + name);
        }
    }

    public static final class Preview {
        public final List<Slot> slots;
        private final File folder;
        private Preview(File folder, List<Slot> slots) {
            this.folder = folder;
            this.slots = Collections.unmodifiableList(new ArrayList<>(slots));
        }
    }

    private static IOException invalid(String message) { return new IOException(message); }

    private static String[] safePath(String path) throws IOException {
        if (path == null || path.isEmpty() || path.length() > 1000 || path.indexOf('\\') >= 0
                || path.indexOf(':') >= 0) throw invalid("Invalid ZIP path.");
        String[] parts = path.split("/", -1);
        if (parts.length > 24) throw invalid("ZIP path is too deep.");
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 240 || part.equals(".") || part.equals(".."))
                throw invalid("Invalid ZIP path.");
            for (int i = 0; i < part.length(); i++) {
                if (Character.isISOControl(part.charAt(i))) throw invalid("Invalid ZIP path.");
            }
        }
        return parts;
    }

    private static Slot slot(String profile, String title, String name, boolean replaces) throws IOException {
        if (!PROFILE.matcher(profile).matches() || !TITLE.matcher(title).matches()
                || !SLOT.matcher(name).matches() || name.trim().isEmpty()
                || name.equals(".") || name.equals("..") || !name.equals(name.trim()))
            throw invalid("Unsupported game, profile, or save slot name.");
        return new Slot(profile, title, name, replaces);
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
    private static String hex(byte[] bytes) {
        final String map = "0123456789abcdef";
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) result.append(map.charAt((b & 255) >>> 4)).append(map.charAt(b & 15));
        return result.toString();
    }

    private static final class Copy {
        final long count, crc;
        final String sha;
        Copy(long count, long crc, String sha) { this.count = count; this.crc = crc; this.sha = sha; }
    }

    private static Copy copy(InputStream in, OutputStream out, long limit, boolean hash) throws IOException {
        CRC32 crc = new CRC32();
        MessageDigest sha = hash ? sha256() : null;
        byte[] bytes = new byte[64 * 1024];
        long count = 0;
        for (int n; (n = in.read(bytes)) != -1;) {
            if (n == 0) continue;
            count += n;
            if (count > limit) throw invalid("Save ZIP exceeds size limit or has a wrong file size.");
            out.write(bytes, 0, n); crc.update(bytes, 0, n);
            if (sha != null) sha.update(bytes, 0, n);
        }
        return new Copy(count, crc.getValue(), sha == null ? "" : hex(sha.digest()));
    }

    private static byte[] read(InputStream stream, int limit) throws IOException {
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            copy(in, out, limit, false);
            return out.toByteArray();
        }
    }

    private static boolean exists(File file) {
        return Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS);
    }

    private static void noLinks(File root, File target) throws IOException {
        Path base = root.toPath().toAbsolutePath().normalize();
        Path child = target.toPath().toAbsolutePath().normalize();
        if (!child.startsWith(base)) throw invalid("Save path outside app storage.");
        if (Files.isSymbolicLink(base)) throw invalid("Symbolic link in save path.");
        Path cursor = base;
        for (Path component : base.relativize(child)) {
            cursor = cursor.resolve(component);
            if (Files.isSymbolicLink(cursor)) throw invalid("Symbolic link in save path.");
        }
    }

    private static void mkdir(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())
            throw invalid("Could not create save directory.");
    }

    private static void erase(File file) throws IOException {
        if (!exists(file)) return;
        if (Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            File[] list = file.listFiles();
            if (list == null) throw invalid("Could not read save directory.");
            for (File child : list) erase(child);
        }
        Files.delete(file.toPath());
    }

    private static void move(File from, File to) throws IOException {
        mkdir(to.getParentFile());
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            // Both paths are within filesDir and are on the same file system.
            Files.move(from.toPath(), to.toPath());
        }
    }

    private static void writeDurable(File file, String text) throws IOException {
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        move(temp, file);
    }

    private static Map<String, ZipEntry> index(ZipFile zip) throws IOException {
        Map<String, ZipEntry> entries = new LinkedHashMap<>();
        Set<String> all = new HashSet<>();
        long size = 0;
        Enumeration<? extends ZipEntry> it = zip.entries();
        while (it.hasMoreElements()) {
            ZipEntry entry = it.nextElement();
            String name = entry.getName();
            if (entry.isDirectory()) name = name.substring(0, name.length() - 1);
            safePath(name);
            if (!all.add(name) || all.size() > MAX_ENTRIES) throw invalid("Duplicate or oversized ZIP.");
            if (entry.isDirectory()) continue;
            if (entry.getSize() < 0 || entry.getSize() > MAX_BYTES ||
                    (size += entry.getSize()) > MAX_BYTES) throw invalid("Save ZIP exceeds size limit.");
            entries.put(name, entry);
        }
        if (entries.isEmpty()) throw invalid("Save ZIP contains no files.");
        return entries;
    }

    private static void validateMetadata(File staged, Slot slot) throws IOException {
        File metadata = new File(staged, SFO);
        if (!metadata.isFile()) throw invalid("Save slot has no decrypted PS4 metadata.");
        ParamSfoData sfo = ParamSfoParser.INSTANCE.parse(read(new FileInputStream(metadata), MAX_METADATA));
        if (sfo == null || !slot.title.equals(sfo.getTitleId()))
            throw invalid("Save metadata does not match game " + slot.title + ".");
        // The validated slot folder is authoritative for legacy GG4 backups.
    }

    private static final class Imported {
        final Slot slot;
        final Map<String, ZipEntry> files = new LinkedHashMap<>();
        final Map<String, JSONObject> checks = new HashMap<>();
        Imported(Slot slot) { this.slot = slot; }
    }

    private Map<String, Imported> identify(ZipFile zip, Map<String, ZipEntry> entries) throws IOException {
        Map<String, Imported> found = new LinkedHashMap<>();
        try {
            if (entries.containsKey("manifest.json")) {
                JSONObject manifest = new JSONObject(new String(read(zip.getInputStream(entries.get("manifest.json")),
                        MAX_MANIFEST), StandardCharsets.UTF_8));
                String title = manifest.getString("namespace");
                int uid = manifest.getInt("localUserId");
                if (manifest.getInt("formatVersion") != 1 || uid < 1000 || uid > 1003)
                    throw invalid("Unsupported Bachata save version, game ID or profile.");
                JSONArray slots = manifest.getJSONArray("slots");
                Set<String> listed = new HashSet<>();
                listed.add("manifest.json");
                if (slots.length() == 0 || slots.length() > 512) throw invalid("Invalid Bachata save slot count.");
                for (int i = 0; i < slots.length(); i++) {
                    JSONObject data = slots.getJSONObject(i);
                    String name = data.getString("directoryName");
                    Slot slot = slot(Integer.toString(uid), title, name, false);
                    Imported imported = new Imported(slot);
                    if (found.put(slot.key(), imported) != null) throw invalid("Duplicate Bachata save slot.");
                    JSONArray files = data.getJSONArray("files");
                    for (int j = 0; j < files.length(); j++) {
                        JSONObject f = files.getJSONObject(j);
                        String path = f.getString("path");
                        safePath(path);
                        String full = "saves/" + name + "/" + path;
                        ZipEntry entry = entries.get(full);
                        if (entry == null || !listed.add(full) || entry.getSize() != f.getLong("size")
                                || entry.getCrc() != f.getLong("crc32")
                                || !f.getString("sha256").matches("(?i)[0-9a-f]{64}"))
                            throw invalid("Bachata save manifest does not match its files.");
                        imported.files.put(path, entry);
                        imported.checks.put(path, f);
                    }
                    if (!imported.files.containsKey(SFO)) throw invalid("Bachata save slot has no PS4 metadata.");
                }
                if (!listed.equals(entries.keySet())) throw invalid("Bachata archive includes files not listed in its manifest.");
                return found;
            }
        } catch (JSONException e) { throw new IOException("Invalid Bachata save manifest.", e); }

        boolean own = entries.keySet().stream().anyMatch(n -> n.startsWith(GG + "/"));
        if (own) {
            for (Map.Entry<String, ZipEntry> e : entries.entrySet()) {
                String[] p = safePath(e.getKey());
                if (p.length < 5 || !p[0].equals(GG)) throw invalid("Invalid GG4 backup path.");
                Slot slot = slot(p[1], p[2], p[3], false);
                Imported imported = found.computeIfAbsent(slot.key(), k -> new Imported(slot));
                String path = String.join("/", Arrays.copyOfRange(p, 4, p.length));
                imported.files.put(path, e.getValue());
            }
            return found;
        }

        // Plain decrypted PS4 archives: locate per-slot metadata, then derive the game ID from that file.
        Map<String, Imported> roots = new LinkedHashMap<>();
        for (Map.Entry<String, ZipEntry> e : entries.entrySet()) {
            String path = e.getKey();
            if (!path.equals(SFO) && !path.endsWith("/" + SFO)) continue;
            String root = path.substring(0, path.length() - SFO.length());
            ParamSfoData info = ParamSfoParser.INSTANCE.parse(read(zip.getInputStream(e.getValue()), MAX_METADATA));
            if (info == null || info.getTitleId() == null) throw invalid("Missing PS4 title ID.");
            String[] parts = root.isEmpty() ? new String[0] : root.substring(0, root.length() - 1).split("/");
            String name = info.getEntries().get("SAVEDATA_DIRECTORY");
            if (name == null && parts.length > 0) name = parts[parts.length - 1];
            if (name == null) throw invalid("PS4 metadata has no save directory.");
            Slot slot = slot("1000", info.getTitleId(), name, false);
            if (found.containsKey(slot.key())) throw invalid("Duplicate decrypted PS4 save slot.");
            Imported imported = new Imported(slot);
            roots.put(root, imported);
            found.put(slot.key(), imported);
        }
        if (roots.isEmpty()) throw invalid("Unsupported save archive. PS3 and encrypted backups are not accepted.");
        for (Map.Entry<String, ZipEntry> e : entries.entrySet()) {
            String root = null;
            for (String candidate : roots.keySet()) if (e.getKey().startsWith(candidate)) {
                if (root != null) throw invalid("Nested decrypted PS4 save folders.");
                root = candidate;
            }
            if (root == null) throw invalid("Archive contains unrelated files.");
            roots.get(root).files.put(e.getKey().substring(root.length()), e.getValue());
        }
        return found;
    }

    public Preview inspect(InputStream input) throws IOException {
        noLinks(files, workRoot());
        mkdir(workRoot());
        File folder = Files.createTempDirectory(workRoot().toPath(), "stage-").toFile();
        LIVE_PREVIEWS.add(folder);
        boolean ok = false;
        try {
            File source = new File(folder, "source.zip");
            try (FileOutputStream out = new FileOutputStream(source)) { copy(input, out, MAX_BYTES, false); }
            List<Slot> slots = new ArrayList<>();
            try (ZipFile zip = new ZipFile(source)) {
                Map<String, Imported> imported = identify(zip, index(zip));
                if (imported.isEmpty() || imported.size() > 512) throw invalid("Invalid save slot count.");
                int index = 0;
                for (Imported item : imported.values()) {
                    Slot slot = item.slot;
                    File staged = new File(folder, "staged/" + index++);
                    if (!item.files.containsKey(SFO)) throw invalid("Save slot has no decrypted PS4 metadata.");
                    for (Map.Entry<String, ZipEntry> e : item.files.entrySet()) {
                        File dest = new File(staged, e.getKey());
                        mkdir(dest.getParentFile());
                        ZipEntry entry = e.getValue();
                        try (InputStream in = zip.getInputStream(entry); FileOutputStream out = new FileOutputStream(dest)) {
                            JSONObject expectation = item.checks.get(e.getKey());
                            Copy got = copy(in, out, entry.getSize(), expectation != null);
                            out.getFD().sync();
                            if (got.count != entry.getSize() || got.crc != entry.getCrc()
                                    || expectation != null && !got.sha.equalsIgnoreCase(expectation.optString("sha256")))
                                throw invalid("Save file checksum does not match.");
                        }
                    }
                    validateMetadata(staged, slot);
                    File dest = slot.resolve(home);
                    noLinks(files, dest);
                    slots.add(slot(slot.profile, slot.title, slot.name, exists(dest)));
                }
            }
            Files.delete(source.toPath());
            ok = true;
            return new Preview(folder, slots);
        } finally {
            if (!ok) {
                LIVE_PREVIEWS.remove(folder);
                try { discard(folder); } catch (IOException ignored) { }
            }
        }
    }

    public void cancel(Preview preview) throws IOException {
        if (preview == null || !preview.folder.getParentFile().equals(workRoot())) return;
        LIVE_PREVIEWS.remove(preview.folder);
        if (exists(preview.folder) && !exists(new File(preview.folder, "journal.json"))) {
            discard(preview.folder);
        }
    }

    private static JSONArray journal(Preview preview) throws JSONException {
        JSONArray slots = new JSONArray();
        for (Slot slot : preview.slots) {
            slots.put(new JSONObject().put("profile", slot.profile).put("title", slot.title)
                    .put("name", slot.name).put("existing", slot.replaces));
        }
        return slots;
    }

    private static List<Slot> readJournal(File file) throws IOException {
        List<Slot> result = new ArrayList<>();
        try {
            JSONArray slots = new JSONArray(new String(read(new FileInputStream(file), MAX_MANIFEST), StandardCharsets.UTF_8));
            if (slots.length() == 0 || slots.length() > 512) throw invalid("Invalid recovery journal.");
            for (int i = 0; i < slots.length(); i++) {
                JSONObject data = slots.getJSONObject(i);
                result.add(slot(data.getString("profile"), data.getString("title"),
                        data.getString("name"), data.getBoolean("existing")));
            }
        } catch (JSONException e) { throw new IOException("Invalid recovery journal.", e); }
        return result;
    }

    public int restore(Preview preview) throws IOException {
        if (preview == null || !preview.folder.getParentFile().equals(workRoot())
                || exists(new File(preview.folder, "journal.json"))) throw invalid("Save preview expired.");
        recover();
        for (int i = 0; i < preview.slots.size(); i++) {
            Slot slot = preview.slots.get(i);
            File dest = slot.resolve(home);
            noLinks(files, dest);
            if (exists(dest) != slot.replaces || !new File(preview.folder, "staged/" + i).isDirectory())
                throw invalid("Save folders changed. Review the ZIP again.");
        }
        try { writeDurable(new File(preview.folder, "journal.json"), journal(preview).toString()); }
        catch (JSONException e) { throw new IOException("Could not prepare save transaction.", e); }
        try {
            for (int i = 0; i < preview.slots.size(); i++) {
                Slot slot = preview.slots.get(i);
                File dest = slot.resolve(home);
                if (slot.replaces) move(dest, new File(preview.folder, "original/" + i));
                move(new File(preview.folder, "staged/" + i), dest);
            }
            writeDurable(new File(preview.folder, "committed"), "ok");
        } catch (IOException e) {
            try { recoverFolder(preview.folder); } catch (IOException rollback) { e.addSuppressed(rollback); }
            throw e;
        }
        // The commit marker makes cleanup safe to retry on a subsequent launch.
        LIVE_PREVIEWS.remove(preview.folder);
        try { discard(preview.folder); } catch (IOException ignored) { }
        return preview.slots.size();
    }

    private void recoverFolder(File folder) throws IOException {
        File journal = new File(folder, "journal.json");
        if (!journal.isFile()) {
            if (!LIVE_PREVIEWS.contains(folder)) {
                try { discard(folder); } catch (IOException ignored) { }
            }
            return;
        }
        LIVE_PREVIEWS.remove(folder);
        if (exists(new File(folder, "committed"))) {
            discard(folder);
            return;
        }
        List<Slot> slots = readJournal(journal);
        for (int i = slots.size() - 1; i >= 0; i--) {
            Slot slot = slots.get(i);
            File dest = slot.resolve(home);
            noLinks(files, dest);
            File backup = new File(folder, "original/" + i);
            File staged = new File(folder, "staged/" + i);
            if (slot.replaces && exists(backup)) {
                erase(dest);
                move(backup, dest);
            } else if (!slot.replaces && !exists(staged)) {
                erase(dest);
            }
        }
        discard(folder);
    }

    private void discard(File folder) throws IOException {
        // Rename out of the recovery namespace before deleting files. A crash during
        // cleanup cannot remove the commit marker while leaving a live journal behind.
        File retired = new File(folder.getParentFile(), "discard-" + UUID.randomUUID());
        move(folder, retired);
        erase(retired);
    }

    public void recover() throws IOException {
        File work = workRoot();
        noLinks(files, work);
        if (!exists(work)) return;
        File[] dirs = work.listFiles();
        if (dirs == null) throw invalid("Could not access saved-game recovery.");
        for (File dir : dirs) {
            if (dir.getName().startsWith("stage-") && Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                recoverFolder(dir);
            } else if (dir.getName().startsWith("discard-")) {
                try { erase(dir); } catch (IOException ignored) { }
            }
        }
    }

    private static List<File> listFolders(File dir) throws IOException {
        if (!exists(dir)) return Collections.emptyList();
        File[] files = dir.listFiles();
        if (files == null) throw invalid("Could not access saved games.");
        Arrays.sort(files, Comparator.comparing(File::getName));
        List<File> folders = new ArrayList<>();
        for (File file : files) if (Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)) folders.add(file);
        return folders;
    }
    private void collectFiles(File root, File base, Map<String, File> result, long[] size) throws IOException {
        File[] entries = base.listFiles();
        if (entries == null) throw invalid("Could not access save folder.");
        Arrays.sort(entries, Comparator.comparing(File::getName));
        for (File file : entries) {
            if (Files.isSymbolicLink(file.toPath())) throw invalid("Symbolic link in save folder.");
            String path = root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
            safePath(path);
            if (file.isDirectory()) collectFiles(root, file, result, size);
            else if (file.isFile()) {
                if (++size[0] >= MAX_ENTRIES || (size[1] += file.length()) > MAX_BYTES)
                    throw invalid("Saved games exceed the ZIP size limit.");
                result.put(path, file);
            }
        }
    }

    /** Returns the number of exported slots. A single supported profile/title uses Bachata v1. */
    public int export(OutputStream target) throws IOException {
        recover();
        Map<Slot, Map<String, File>> saves = new LinkedHashMap<>();
        long[] size = new long[2];
        for (File user : listFolders(home)) {
            noLinks(files, user);
            if (!PROFILE.matcher(user.getName()).matches()) continue;
            File saveRoot = new File(user, "savedata");
            noLinks(files, saveRoot);
            for (File title : listFolders(saveRoot)) {
                if (!TITLE.matcher(title.getName()).matches()) continue;
                for (File dir : listFolders(title)) {
                    if (!new File(dir, SFO).isFile()) continue;
                    Slot slot = slot(user.getName(), title.getName(), dir.getName(), false);
                    noLinks(files, new File(dir, SFO));
                    validateMetadata(dir, slot);
                    Map<String, File> entries = new LinkedHashMap<>();
                    collectFiles(dir, dir, entries, size);
                    saves.put(slot, entries);
                }
            }
        }
        if (saves.isEmpty()) throw invalid("No decrypted PS4 saves found.");
        if (saves.size() > 512) throw invalid("Too many save slots for one archive.");
        Slot first = saves.keySet().iterator().next();
        boolean bachata = first.profile.matches("100[0-3]") &&
                saves.keySet().stream().allMatch(s -> s.profile.equals(first.profile) && s.title.equals(first.title));
        try (ZipOutputStream zip = new ZipOutputStream(target)) {
            JSONArray manifestSlots = new JSONArray();
            for (Map.Entry<Slot, Map<String, File>> save : saves.entrySet()) {
                Slot slot = save.getKey();
                JSONArray manifestFiles = new JSONArray();
                for (Map.Entry<String, File> entry : save.getValue().entrySet()) {
                    String path = entry.getKey();
                    File file = entry.getValue();
                    zip.putNextEntry(new ZipEntry((bachata ? "saves/" + slot.name : GG + "/" + slot.key()) + "/" + path));
                    long expected = file.length();
                    Copy got;
                    try (InputStream in = new FileInputStream(file)) { got = copy(in, zip, expected, bachata); }
                    if (got.count != expected) throw invalid("GG4 source save file changed.");
                    zip.closeEntry();
                    if (bachata) manifestFiles.put(new JSONObject().put("path", path).put("size", got.count)
                            .put("sha256", got.sha).put("crc32", got.crc));
                }
                if (bachata) {
                    ParamSfoData meta = ParamSfoParser.INSTANCE.parse(read(new FileInputStream(save.getValue().get(SFO)), MAX_METADATA));
                    JSONObject saved = new JSONObject().put("directoryName", slot.name)
                            .put("kind", slot.name.startsWith("sce_sdmemory") ? "SAVE_DATA_MEMORY" : "GAME_SAVE")
                            .put("files", manifestFiles);
                    if (meta != null) {
                        if (meta.getTitle() != null) saved.put("title", meta.getTitle());
                        String blocks = meta.getEntries().get("SAVEDATA_BLOCKS");
                        if (blocks != null) try { saved.put("savedataBlocks", Long.decode(blocks)); }
                        catch (NumberFormatException ignored) { }
                    }
                    manifestSlots.put(saved);
                }
            }
            if (bachata) {
                byte[] manifest = new JSONObject().put("formatVersion", 1).put("generator", "GG4 Save Bridge")
                        .put("createdAtMs", System.currentTimeMillis()).put("namespace", first.title)
                        .put("localUserId", Integer.parseInt(first.profile)).put("restorePolicy", "NORMAL")
                        .put("slots", manifestSlots).toString().getBytes(StandardCharsets.UTF_8);
                if (manifest.length > MAX_MANIFEST) throw invalid("Export manifest is too large.");
                zip.putNextEntry(new ZipEntry("manifest.json"));
                zip.write(manifest);
                zip.closeEntry();
            }
        } catch (JSONException e) { throw new IOException("Could not write Bachata save metadata.", e); }
        return saves.size();
    }
}
