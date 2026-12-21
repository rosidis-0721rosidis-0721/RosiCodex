package cn.rosidis.codex;

import static org.junit.jupiter.api.Assertions.*;

import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;

class LookupTest {
    @TempDir Path home;
    final UUID world = UUID.randomUUID(), buyer = UUID.randomUUID(), other = UUID.randomUUID();
    final Archive.Site a = Archive.Site.point(world, "unit", 500, 64, -111, 3),
            b = Archive.Site.point(world, "unit", 1400, 64, 22, 5);

    private static Catalog catalog() {
        return new Catalog(
                """
                title: Test
                bindings: {'unit:alias': unit}
                structures:
                  unit:
                    name: Unit A
                    icon: MAP
                    section: overworld
                    keys: ['unit:main']
                    chests: ['unit:a', 'unit:b']
                    secret: withheld
                    price: {DIAMOND: 4}
                  two: {name: Duplicate, icon: MAP, section: overworld}
                  three: {name: Duplicate, icon: MAP, section: overworld}
                bosses:
                  subject: {name: Subject, icon: BOOK, parent: unit, detect: 'encounter:subject'}
                """);
    }

    @Test
    void uniqueTargetsAndPricedRoutes() {
        var c = catalog();
        var e = c.entries.get("unit");
        for (String key : List.of("unit", "unit:alias", "unit:main", "  UNIT A "))
            assertSame(e, c.structure(key));
        for (String key : List.of("missing", "Duplicate", "subject", "SUBJECT"))
            assertNull(c.structure(key));
        assertEquals(List.of(e), new Route(Section.OVERWORLD, Route.Tab.LOCATE, 0).entries(c));
        assertEquals(3, new Route(Section.OVERWORLD, Route.Tab.PLACES, 0).entries(c).size());
    }

    @Test
    void immutableDirectoryExcludesSecretsAndCoordinates() {
        var directory = catalog().directory();
        assertEquals(
                Set.of("name", "section", "kind", "parent", "lookup", "keys", "chests"),
                directory.get("unit").keySet());
        assertFalse(directory.toString().contains("withheld"));
        assertEquals("unit:a,unit:b", directory.get("unit").get("chests"));
        assertEquals("unit", directory.get("subject").get("parent"));
        assertEquals("false", directory.get("two").get("lookup"));
        assertEquals("true", directory.get("unit").get("lookup"));
        assertThrows(UnsupportedOperationException.class, () -> directory.clear());
        assertThrows(UnsupportedOperationException.class, () -> directory.get("unit").clear());
    }

    @Test
    void multiTableJournalPreservesExistingIds() {
        String base =
                "title: Unit\nstructures:\n  old: {name: Manual, icon: MAP, keys: ['unit:main']}\n";
        String automatic =
                "structures:\n  'unit:entry': {keys: ['unit:main'], chests: ['unit:a','unit:b']}\n";
        var c = new Catalog(JournalImport.combine(base, List.of(automatic)));
        assertSame(c.entries.get("old"), c.byChest.get("unit:a"));
        assertSame(c.structure("unit:entry"), c.byChest.get("unit:b"));
        assertEquals("Manual", c.byChest.get("unit:b").name());
    }

    @Test
    void onlySuccessfulSalesReplacePersonalReceipt() throws Exception {
        var db = new Archive(home);
        assertTrue(db.receipt(buyer).isEmpty());
        assertEquals(Archive.Checkout.SOLD, db.sell(a, buyer, 100, 0, () -> true));
        assertEquals(
                Archive.Checkout.UNAVAILABLE,
                db.sell(a, other, 200, 0, () -> fail("already sold")));
        assertTrue(db.receipt(other).isEmpty());
        assertEquals(Archive.Checkout.INSUFFICIENT, db.sell(b, buyer, 300, 0, () -> false));
        assertEquals(a, db.receipt(buyer).orElseThrow());
        db.flush();
        var after = new Archive(home);
        assertEquals(a, after.receipt(buyer).orElseThrow());
        assertEquals(Archive.Checkout.SOLD, after.sell(b, buyer, 400, 0, () -> true));
        assertEquals(b, after.receipt(buyer).orElseThrow());
    }

    @Test
    void readOnlyLookupIncludesSoldAndFiltersBorderWorldAndEntry() throws Exception {
        var db = new Archive(home);
        db.add(a);
        db.add(b);
        assertEquals(Archive.Checkout.SOLD, db.sell(a, buyer, 100, 0, () -> true));
        var origin = new NativeSearch.Origin(world, 0, 0);
        assertEquals(a, db.nearest(world, "unit", 0, 0));
        assertEquals(b, db.nearestInside(world, "unit", 0, 0, s -> s.cx() > 600));
        assertNull(db.nearestInside(world, "unit", 0, 0, s -> false));
        assertEquals(a, FreeLookup.closer(origin, "unit", b, a));
        assertEquals(
                b,
                FreeLookup.closer(
                        origin, "unit", b, Archive.Site.point(other, "unit", 1, 0, 1, 0)));
        assertEquals(
                b,
                FreeLookup.closer(
                        origin, "unit", b, Archive.Site.point(world, "wrong", 1, 0, 1, 0)));
        assertTrue(db.freshness.clear(b));
        assertTrue(db.receipt(other).isEmpty());
        assertEquals(0, db.last(other));
    }

    @Test
    void delegatedPermissionCanBeRevokedAndNeverGrantsAdministration() {
        Set<String> permissions = new HashSet<>();
        var sender =
                (CommandSender)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class[] {CommandSender.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "isOp" -> permissions.contains("op");
                                            case "hasPermission" -> permissions.contains(args[0]);
                                            default -> throw new AssertionError(method);
                                        });
        assertFalse(FreeLookup.allowed(sender));
        permissions.add("rosicodex.lock.free");
        assertTrue(FreeLookup.allowed(sender));
        assertFalse(RosiCodex.admin(sender));
        permissions.clear();
        assertFalse(FreeLookup.allowed(sender));
        permissions.add("rosicodex.admin");
        assertTrue(FreeLookup.allowed(sender));
        permissions.clear();
        permissions.add("op");
        assertTrue(FreeLookup.allowed(sender));
    }

    @Test
    void confirmationCopyHasOnlyTimingAndTerms() {
        String copy = String.join(" ", Menu.terms());
        assertFalse(copy.replace("30 秒", "").matches(".*[0-9].*"));
        assertFalse(copy.contains("格"));
        assertTrue(copy.contains("自动支付"));
        assertTrue(copy.contains("成交后"));
    }

    @Test
    void commandAliasesResolveOnlyUniqueEntries() {
        var c =
                new Catalog(
                        """
                        title: Test
                        structures:
                          'demo:alpha': {name: 'Bridge · A', icon: MAP, keys: ['demo:left']}
                          'demo:beta': {name: 'Bridge · B', icon: MAP, keys: ['demo:right']}
                          'unit:alpha': {name: 'Pass · C', icon: MAP}
                        """);
        assertNull(c.structure("Bridge"));
        assertNull(c.structure("alpha"));
        assertSame(c.entries.get("demo:alpha"), c.structure("left"));
        assertSame(c.entries.get("demo:beta"), c.structure("beta"));
        assertSame(c.entries.get("unit:alpha"), c.structure("Pass"));
        assertEquals("lock", RosiCodex.action("锁定"));
        assertEquals("free", RosiCodex.action("免费锁定"));
    }
}
