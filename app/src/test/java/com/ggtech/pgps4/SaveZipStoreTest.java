package com.ggtech.pgps4;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

import static org.junit.Assert.*;

public class SaveZipStoreTest {
    @Rule public final TemporaryFolder folders = new TemporaryFolder();
    private static final String TITLE = "CUSA01022", SLOT = "SAVE-00", PROFILE = "1000";
    private static final String METADATA = "sce_sys/param.sfo";
    private static final byte[] SYNTHETIC = "synthetic checkpoint fixture".getBytes(StandardCharsets.UTF_8);

    @Test public void bachataToCheckpointToBachataRoundtrip() throws Exception {
        File files = folders.newFolder();
        SaveZipStore store = new SaveZipStore(files);
        Map<String, byte[]> source = sample();
        SaveZipStore.Preview preview = store.inspect(new ByteArrayInputStream(bachata(source, false)));
        assertEquals(1, preview.slots.size());
        assertFalse(preview.slots.get(0).replaces);
        assertFalse(gameSlot(files).exists());
        assertEquals(1, store.restore(preview));
        for (Map.Entry<String, byte[]> item : source.entrySet())
            assertArrayEquals(item.getValue(), Files.readAllBytes(new File(gameSlot(files), item.getKey()).toPath()));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertEquals(1, store.export(output));
        Map<String, byte[]> exported = unpack(output.toByteArray());
        JSONObject manifest = new JSONObject(new String(exported.get("manifest.json"), StandardCharsets.UTF_8));
        assertEquals(1, manifest.getInt("formatVersion"));
        assertEquals(TITLE, manifest.getString("namespace"));
        assertEquals(1000, manifest.getInt("localUserId"));
        for (Map.Entry<String, byte[]> item : source.entrySet())
            assertArrayEquals(item.getValue(), exported.get("saves/" + SLOT + "/" + item.getKey()));
        SaveZipStore.Preview again = store.inspect(new ByteArrayInputStream(output.toByteArray()));
        assertTrue(again.slots.get(0).replaces);
        assertEquals(1, store.restore(again));
    }

    @Test public void rejectWrongManifestChecksumAndTraversal() throws Exception {
        File files = folders.newFolder();
        SaveZipStore store = new SaveZipStore(files);
        assertThrows(IOException.class, () -> store.inspect(new ByteArrayInputStream(bachata(sample(), true))));
        assertThrows(IOException.class, () -> store.inspect(new ByteArrayInputStream(zip(
                Collections.singletonMap("../../../checkpoint", SYNTHETIC)))));
        assertFalse(gameSlot(files).exists());
    }

    @Test public void legacyPhysicalSlotWinsAndMultipleProfilesExportAsLegacy() throws Exception {
        File files = folders.newFolder();
        SaveZipStore store = new SaveZipStore(files);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (int profile : new int[]{1000, 1001})
            for (Map.Entry<String, byte[]> item : sample().entrySet())
                entries.put("gg4-saves-v1/" + profile + "/" + TITLE + "/SAVE-01/" + item.getKey(), item.getValue());
        SaveZipStore.Preview preview = store.inspect(new ByteArrayInputStream(zip(entries)));
        assertEquals(2, preview.slots.size());
        assertEquals("SAVE-01", preview.slots.get(0).name);
        assertEquals(2, store.restore(preview));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertEquals(2, store.export(output));
        assertEquals(entries.keySet(), unpack(output.toByteArray()).keySet());
    }

    @Test public void interruptionRecoversOldSaveBeforeAnyOtherOperations() throws Exception {
        File files = folders.newFolder();
        File existing = gameSlot(files);
        assertTrue(existing.mkdirs());
        Files.write(new File(existing, "DMC5_CHECKPNT").toPath(), new byte[]{2});
        File stage = new File(files, ".gg4-save-transfers/stage-simulated");
        File original = new File(stage, "original/0");
        assertTrue(original.mkdirs());
        Files.write(new File(original, "DMC5_CHECKPNT").toPath(), new byte[]{1});
        JSONObject slot = new JSONObject().put("profile", PROFILE).put("title", TITLE)
                .put("name", SLOT).put("existing", true);
        Files.write(new File(stage, "journal.json").toPath(), new JSONArray().put(slot).toString().getBytes(StandardCharsets.UTF_8));
        new SaveZipStore(files).recover();
        assertArrayEquals(new byte[]{1}, Files.readAllBytes(new File(existing, "DMC5_CHECKPNT").toPath()));
        assertFalse(stage.exists());
    }

    @Test public void recoverCommittedStageDoesNotRollBack() throws Exception {
        File files = folders.newFolder();
        File existing = gameSlot(files);
        assertTrue(existing.mkdirs());
        Files.write(new File(existing, "DMC5_CHECKPNT").toPath(), new byte[]{2});
        File stage = new File(files, ".gg4-save-transfers/stage-simulated");
        File original = new File(stage, "original/0");
        assertTrue(original.mkdirs());
        Files.write(new File(original, "DMC5_CHECKPNT").toPath(), new byte[]{1});
        JSONObject slot = new JSONObject().put("profile", PROFILE).put("title", TITLE)
                .put("name", SLOT).put("existing", true);
        Files.write(new File(stage, "journal.json").toPath(), new JSONArray().put(slot).toString().getBytes(StandardCharsets.UTF_8));
        Files.write(new File(stage, "committed").toPath(), "ok".getBytes(StandardCharsets.UTF_8));
        new SaveZipStore(files).recover();
        assertArrayEquals(new byte[]{2}, Files.readAllBytes(new File(existing, "DMC5_CHECKPNT").toPath()));
        assertFalse(stage.exists());
    }

    @Test public void orphanedPreviewIsCleanedButVisiblePreviewSurvivesRecovery() throws Exception {
        File files = folders.newFolder();
        SaveZipStore store = new SaveZipStore(files);
        SaveZipStore.Preview preview = store.inspect(new ByteArrayInputStream(bachata(sample(), false)));
        File orphan = new File(files, ".gg4-save-transfers/stage-orphan");
        assertTrue(orphan.mkdirs());
        Files.write(new File(orphan, "source.zip").toPath(), "not a committed transaction".getBytes(StandardCharsets.UTF_8));
        store.recover();
        assertFalse(orphan.exists());
        assertEquals(1, store.restore(preview));
    }

    @Test public void stalePreviewDoesNotReplaceNewSave() throws Exception {
        File files = folders.newFolder();
        SaveZipStore store = new SaveZipStore(files);
        SaveZipStore.Preview preview = store.inspect(new ByteArrayInputStream(bachata(sample(), false)));
        File dest = gameSlot(files);
        assertTrue(dest.mkdirs());
        Files.write(new File(dest, "DMC5_CHECKPNT").toPath(), new byte[]{3});
        assertThrows(IOException.class, () -> store.restore(preview));
        assertArrayEquals(new byte[]{3}, Files.readAllBytes(new File(dest, "DMC5_CHECKPNT").toPath()));
        store.cancel(preview);
    }

    private static File gameSlot(File files) {
        return new File(files, "runtime/user/home/" + PROFILE + "/savedata/" + TITLE + "/" + SLOT);
    }

    private static Map<String, byte[]> sample() throws IOException {
        Map<String, byte[]> data = new LinkedHashMap<>();
        data.put("DMC5_CHECKPNT", SYNTHETIC);
        data.put("DMC5_INFO", new byte[]{1, 2, 3});
        data.put("DMC5_PROFILE", new byte[]{2, 4, 6});
        data.put("sce_sys/icon0.png", new byte[]{11, 22, 33});
        data.put(METADATA, sfo());
        return data;
    }

    private static byte[] sfo() throws IOException {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("TITLE_ID", TITLE);
        fields.put("SAVEDATA_DIRECTORY", SLOT);
        fields.put("TITLE", "Synthetic DmC");
        ByteArrayOutputStream keys = new ByteArrayOutputStream(), values = new ByteArrayOutputStream();
        ByteBuffer entries = ByteBuffer.allocate(fields.size() * 16).order(ByteOrder.LITTLE_ENDIAN);
        for (Map.Entry<String, String> e : fields.entrySet()) {
            byte[] key = (e.getKey() + "\0").getBytes(StandardCharsets.UTF_8);
            byte[] value = (e.getValue() + "\0").getBytes(StandardCharsets.UTF_8);
            entries.putShort((short) keys.size()).putShort((short) 0x0204)
                    .putInt(value.length).putInt(value.length).putInt(values.size());
            keys.write(key);
            values.write(value);
        }
        int keyStart = 20 + entries.capacity();
        return ByteBuffer.allocate(keyStart + keys.size() + values.size()).order(ByteOrder.LITTLE_ENDIAN)
                .put(new byte[]{0, 0x50, 0x53, 0x46}).putInt(0x0101)
                .putInt(keyStart).putInt(keyStart + keys.size()).putInt(fields.size())
                .put(entries.array()).put(keys.toByteArray()).put(values.toByteArray()).array();
    }

    private static byte[] bachata(Map<String, byte[]> data, boolean wrongSha) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        JSONArray listed = new JSONArray();
        for (Map.Entry<String, byte[]> e : data.entrySet()) {
            entries.put("saves/" + SLOT + "/" + e.getKey(), e.getValue());
            CRC32 crc = new CRC32(); crc.update(e.getValue());
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(e.getValue());
            if (wrongSha) digest[0] ^= 1;
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
            listed.put(new JSONObject().put("path", e.getKey()).put("size", e.getValue().length)
                    .put("crc32", crc.getValue()).put("sha256", hex.toString()));
        }
        JSONObject manifest = new JSONObject().put("formatVersion", 1)
                .put("generator", "Bachata S4 Save Manager").put("namespace", TITLE)
                .put("localUserId", 1000).put("restorePolicy", "NORMAL")
                .put("slots", new JSONArray().put(new JSONObject().put("directoryName", SLOT)
                        .put("kind", "GAME_SAVE").put("files", listed)));
        entries.put("manifest.json", manifest.toString().getBytes(StandardCharsets.UTF_8));
        return zip(entries);
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static Map<String, byte[]> unpack(byte[] bytes) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null;) entries.put(e.getName(), zip.readAllBytes());
        }
        return entries;
    }
}
