package cn.rosidis.codex;

import java.io.IOException;
import java.nio.file.*;
import java.util.regex.Pattern;

/** No Bukkit calls here. The caller captures world identity on the player's scheduler. */
final class RegionEvidence {
    record WorldPath(Path path, String dimension) {}
    private static final Pattern REGION_NAME = Pattern.compile("r[.]-?[0-9]+[.]-?[0-9]+[.](mca|b_linear|linear|blinear)");

    static Path region(WorldPath world) throws IOException {
        Path root=world.path().toAbsolutePath().normalize();
        String dim=world.dimension();
        // World#getWorldFolder may already include DIM-1 or DIM1.
        if (!dim.isEmpty() && !root.endsWith(dim)) {
            Path nested=root.resolve(dim);
            if (Files.isDirectory(nested.resolve("region"))) root=nested;
            else if (!Files.isDirectory(root.resolve("region")) ||
                    Files.exists(root.resolve("DIM1")) || Files.exists(root.resolve("DIM-1")))
                throw new IOException("无法确认维度区块存档 "+dim);
        }
        if (!Files.notExists(root.resolve("sectors")) || !Files.notExists(root.resolve("sector")))
            throw new IOException("当前区块存储格式不支持直接核验");
        Path dir=root.resolve("region");
        if (!Files.isDirectory(dir) || !Files.isReadable(dir))
            throw new IOException("无法读取 region 目录");
        // Reject empty, unrecognized and ambiguous layouts. Never assume missing data is safe.
        try (DirectoryStream<Path> ds=Files.newDirectoryStream(dir)) {
            int n=0;
            for (Path p: ds) {
                String f=p.getFileName().toString();
                if (REGION_NAME.matcher(f).matches() && Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)
                    && Files.size(p)>=(f.endsWith(".mca")?8192:1)) return dir;
                if (++n>=512) break;
            }
        }
        throw new IOException("没有可识别的区块索引");
    }
    static TargetChunk.State check(Path dir, Archive.Site site) throws IOException {
        var state=TargetChunk.check(dir,site.cx()>>4,site.cz()>>4);
        if(!Files.isDirectory(dir)) throw new IOException("存档目录已变化");
        return state;
    }
    static boolean empty(WorldPath world,Archive.Site site) throws IOException {
        var state=check(region(world),site);
        return state==TargetChunk.State.ABSENT || state==TargetChunk.State.QUIET;
    }
}
