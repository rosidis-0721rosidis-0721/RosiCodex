package cn.rosidis.codex;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.function.Consumer;

/** Isolated from both the old history config and its last-known-good copy. */
final class LostStore {
    static final String FILE = "lost-book.yml";
    private final Path file;
    private volatile LostBook active;
    private volatile boolean fallback;

    LostStore(Path dir) {
        file = dir.resolve(FILE);
    }

    LostBook get() {
        return active;
    }

    synchronized void init(Catalog catalog, Consumer<String> warn) {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return;
        try { reload(catalog, true); }
        catch (Exception ex) {
            fallback = true;
            warn.accept("佚书文件无效，未加载。 " + ex.getMessage());
        }
    }

    synchronized LostBook reload(Catalog catalog, boolean apply) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 256 * 1024)
            throw new IOException("lost-book.yml 缺失、为链接或超过 256 KiB");
        var next = LostBook.parse(Files.readString(file, StandardCharsets.UTF_8));
        var missing = next.missing(catalog);
        if (!missing.isEmpty()) throw new IOException("无效遗迹 " + missing + "，请用 rosicodex ids 核对");
        if (apply) {
            active = next;
            fallback = false;
        }
        return next;
    }

    String status(Catalog catalog) {
        var current = active;
        if (current == null) return "佚书暂不可用";
        var missing = current.missing(catalog);
        return "佚书 · "
                + current.title()
                + " · "
                + current.pageCount()
                + " 页 · "
                + (fallback
                        ? "已回退"
                        : current.live() == 0 ? "残本" : ("已接入 " + current.live() + " 组印记"))
                + (missing.isEmpty() ? "" : " · 缺少 " + missing);
    }
}
