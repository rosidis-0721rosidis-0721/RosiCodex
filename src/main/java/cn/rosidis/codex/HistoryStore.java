package cn.rosidis.codex;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * Separate from the gameplay catalog. An invalid edit cannot reset the directory or its progress.
 */
final class HistoryStore {
    static final String FILE = "history.yml";
    private final Path path, backup;
    private volatile Chronicle active;
    private volatile boolean fallback;
    private static final int MAX = 256 * 1024;

    HistoryStore(Path dir) {
        this(dir, dir);
    }

    HistoryStore(Path dir, Path cache) {
        path = dir.resolve(FILE);
        backup = cache.resolve("history-last-good.yml");
    }

    Chronicle get() {
        return active;
    }

    String status(Catalog c) {
        if (active == null) return "史册暂不可用";
        var unknown = active.missing(c);
        return "史册 · "
                + active.title()
                + (fallback ? " · 已回退" : " · 正常")
                + (unknown.isEmpty() ? "" : " · 未收录地点 " + unknown);
    }

    private static String read(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX)
            throw new IOException(file.getFileName() + " 缺失、为链接或超过 256 KiB");
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    private void backup(String text) throws IOException {
        var tmp = Files.createTempFile(backup.getParent(), ".history-", ".tmp");
        try {
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            try {
                Files.move(
                        tmp,
                        backup,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, backup, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    synchronized void init(Catalog c, Consumer<String> warn) {
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)
                && Files.notExists(backup, LinkOption.NOFOLLOW_LINKS)) return;
        try {
            try { active = Chronicle.parse(read(backup)); }
            catch (Exception ignored) { active = null; }
            reload(c, true);
        } catch (Exception ex) {
            fallback = true;
            warn.accept("史册加载失败，保留最后一次有效内容。 " + ex.getMessage());
        }
    }

    synchronized Chronicle reload(Catalog c, boolean apply) throws IOException {
        var data = read(path);
        var next = Chronicle.parse(data);
        // Existing packs can be temporarily absent. Reject new unresolved IDs on a live edit.
        if (active != null) {
            var unknown = new ArrayList<>(next.missing(c));
            unknown.removeAll(active.missing(c));
            if (!unknown.isEmpty())
                throw new IOException("未找到这些遗迹 ID " + unknown + "，请用 rosicodex ids 核对");
        }
        if (apply) {
            backup(data);
            active = next;
            fallback = false;
        }
        return next;
    }
}
