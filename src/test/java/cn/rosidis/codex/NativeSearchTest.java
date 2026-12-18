package cn.rosidis.codex;

import static cn.rosidis.codex.NativeSearch.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class NativeSearchTest {
    UUID uid = UUID.randomUUID();
    Origin here = new Origin(uid, 12000000, -13000000);

    Archive.Site make(int x, int z) {
        return Archive.Site.point(uid, "a", x, 56, z, 0);
    }

    @Test
    void awayFromSpawn() {
        var spawn = make(0, 0);
        var close = make(here.x() + 120, here.z() + 50);
        var result = closest(here, "a", List.of(spawn, close), spawn, false);
        assertEquals(close, result.target());
        assertTrue(result.nativePoint());
        assertEquals(130, result.blocks());
        assertFalse(result.validAt(uid, 0, 0));
        assertFalse(result.validAt(UUID.randomUUID(), here.x(), here.z()));
        assertTrue(result.validAt(uid, here.x(), here.z()));
        assertFalse(result.coordinates().contains("Y"));
    }

    @Test
    void zeroMatches() {
        var stale = make(0, 0);
        assertNull(closest(here, "a", List.of(), stale, false));
        assertEquals(stale, closest(here, "a", List.of(), stale, true).target());
        assertNull(closest(here, "b", List.of(stale), stale, true));
        assertNull(closest(new Origin(UUID.randomUUID(), 0, 0), "a", List.of(stale), stale, true));
    }

    @Test
    void blendedLocations() {
        var a = make(-9000000, -28000000);
        var b = make(0, 0);
        var o = new Origin(uid, -9000000, -28000001);
        assertEquals(a, closest(o, "a", List.of(b), a, false).target());
        assertEquals(a, closest(o, "a", List.of(b, a), null, false).target());
        assertTrue(closest(new Origin(uid, 0, 0), "a", List.of(b), null, false).atTarget());
    }

    @Test
    void radius() throws Exception {
        String empty =
                new String(
                        getClass().getResourceAsStream("/catalog.yml").readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(32, new Catalog(empty).locateRadius);
        assertEquals(
                0,
                new Catalog(empty.replace("locate-radius: 32", "locate-radius: 0")).locateRadius);
        assertThrows(
                IllegalArgumentException.class,
                () -> new Catalog(empty.replace("locate-radius: 32", "locate-radius: 101")));
    }
}
