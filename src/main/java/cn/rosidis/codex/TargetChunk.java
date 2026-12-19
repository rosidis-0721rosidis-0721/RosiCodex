package cn.rosidis.codex;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.zip.*;

/** Reads a single Anvil entry off the server thread. Never asks the server to load a chunk.
 * InhabitedTime is a conservative activity signal, not proof that somebody entered a structure. */
final class TargetChunk {
    private TargetChunk() {}
    enum State { ABSENT, QUIET, ACTIVE, UNKNOWN }
    private static final int SECTOR = 4096;
    private static final int LIMIT = 8 * 1024 * 1024;

    static State check(Path regionDir, int chunkX, int chunkZ) {
        try {
            if (regionDir == null || !Files.isDirectory(regionDir) || !Files.isReadable(regionDir))
                return State.UNKNOWN;
            String base = "r." + (chunkX >> 5) + "." + (chunkZ >> 5);
            for (String ext : new String[]{".linear", ".b_linear", ".blinear", ".sf", ".mcr"}) {
                if (!Files.notExists(regionDir.resolve(base + ext), LinkOption.NOFOLLOW_LINKS))
                    return State.UNKNOWN;
            }
            if (!Files.notExists(regionDir.resolve("c." + chunkX + "." + chunkZ + ".mcc"),
                                 LinkOption.NOFOLLOW_LINKS)) return State.UNKNOWN;
            Path file = regionDir.resolve(base + ".mca");
            if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return State.ABSENT;
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return State.UNKNOWN;
            int slot = 4 * ((chunkX & 31) + ((chunkZ & 31) << 5));
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ,
                                                       LinkOption.NOFOLLOW_LINKS)) {
                long fileSize = channel.size();
                if (fileSize < 2 * SECTOR) return State.UNKNOWN;
                int location = read(channel, slot, 4).getInt();
                if (location == 0) return State.ABSENT;
                int timestamp = read(channel, SECTOR + slot, 4).getInt();
                long offset = (long) (location >>> 8) * SECTOR;
                int capacity = (location & 255) * SECTOR;
                // A currently open region may not have padded its last sector yet.
                if (capacity == 0 || offset < 2 * SECTOR || offset + capacity - SECTOR >= fileSize)
                    return State.UNKNOWN;
                ByteBuffer header = read(channel, offset, 5);
                int length = header.getInt(), scheme = header.get() & 255;
                if (length <= 1 || length > capacity - 4 || offset + 4 + length > fileSize
                        || scheme < 1 || scheme > 3) return State.UNKNOWN;
                byte[] data = read(channel, offset + 5, length - 1).array();
                // Do not treat a moving chunk or an incomplete write as a clean target.
                if (read(channel, slot, 4).getInt() != location ||
                        read(channel, SECTOR + slot, 4).getInt() != timestamp) return State.UNKNOWN;
                return decode(data, scheme, chunkX, chunkZ);
            }
        } catch (IOException | RuntimeException ex) {
            return State.UNKNOWN;
        }
    }

    private static ByteBuffer read(FileChannel file, long offset, int size) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(size);
        while (buffer.hasRemaining())
            if (file.read(buffer, offset + buffer.position()) <= 0) throw new EOFException();
        return buffer.flip();
    }

    private static State decode(byte[] data, int scheme, int x, int z) throws IOException {
        ByteArrayInputStream encoded = new ByteArrayInputStream(data);
        Inflater inflater = scheme == 2 ? new Inflater() : null;
        try (InputStream in = switch (scheme) {
            case 1 -> new GZIPInputStream(encoded, 8192);
            case 2 -> new InflaterInputStream(encoded, inflater, 8192);
            case 3 -> encoded;
            default -> throw new IOException();
        }) {
            byte[] nbt = in.readNBytes(LIMIT + 1);
            if (nbt.length > LIMIT) return State.UNKNOWN;
            if (inflater != null && (!inflater.finished() || inflater.getRemaining() != 0
                    || encoded.available() != 0)) return State.UNKNOWN;
            if (scheme == 1) {
                // GZIPInputStream silently ignores some trailing garbage.
                CRC32 crc = new CRC32();
                crc.update(nbt);
                ByteBuffer end = ByteBuffer.wrap(data, data.length - 8, 8).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                if (end.getInt() != (int) crc.getValue() || end.getInt() != nbt.length)
                    return State.UNKNOWN;
            }
            return new Tags(nbt).inspect(x, z);
        } finally {
            if (inflater != null) inflater.end();
        }
    }

    // Validate the entire root, never accepting matching fields hidden inside nested compounds.
    private static final class Tags {
        final DataInputStream in;
        int remaining = 100_000;
        Tags(byte[] data) { in = new DataInputStream(new ByteArrayInputStream(data)); }

        State inspect(int x, int z) throws IOException {
            if (in.readUnsignedByte() != 10) return State.UNKNOWN;
            in.readUTF();
            boolean foundX = false, foundZ = false;
            long inhabited = -1;
            int type;
            while ((type = in.readUnsignedByte()) != 0) {
                switch (in.readUTF()) {
                    case "xPos" -> {
                        if (foundX || type != 3 || in.readInt() != x) return State.UNKNOWN;
                        foundX = true;
                    }
                    case "zPos" -> {
                        if (foundZ || type != 3 || in.readInt() != z) return State.UNKNOWN;
                        foundZ = true;
                    }
                    case "InhabitedTime" -> {
                        if (inhabited != -1 || type != 4 || (inhabited = in.readLong()) < 0)
                            return State.UNKNOWN;
                    }
                    default -> skip(type, 1);
                }
            }
            if (!foundX || !foundZ || inhabited < 0 || in.read() != -1) return State.UNKNOWN;
            return inhabited == 0 ? State.QUIET : State.ACTIVE;
        }

        void skip(int type, int depth) throws IOException {
            if (depth > 64 || --remaining < 0) throw new IOException();
            switch (type) {
                case 1 -> in.skipNBytes(1);
                case 2 -> in.skipNBytes(2);
                case 3, 5 -> in.skipNBytes(4);
                case 4, 6 -> in.skipNBytes(8);
                case 7, 11, 12 -> {
                    int length = in.readInt();
                    int bytes = type == 7 ? 1 : type == 11 ? 4 : 8;
                    if (length < 0 || length > in.available() / bytes) throw new IOException();
                    in.skipNBytes((long) length * bytes);
                }
                case 8 -> in.readUTF();
                case 9 -> {
                    int item = in.readUnsignedByte(), count = in.readInt();
                    if (count < 0 || count > remaining || item > 12 || (item == 0 && count != 0))
                        throw new IOException();
                    for (int i = 0; i < count; i++) skip(item, depth + 1);
                }
                case 10 -> {
                    int child;
                    while ((child = in.readUnsignedByte()) != 0) {
                        in.readUTF();
                        skip(child, depth + 1);
                    }
                }
                default -> throw new IOException();
            }
        }
    }
}
