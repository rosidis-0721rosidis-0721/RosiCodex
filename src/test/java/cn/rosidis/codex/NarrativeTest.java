package cn.rosidis.codex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import static org.junit.jupiter.api.Assertions.*;

class NarrativeTest {
    @TempDir Path dir;
    Catalog catalog = new Catalog("title: Test\nstructures:\n  example: {name: Sample, icon: MAP}\n");
    String history() {
        StringBuilder b = new StringBuilder("format: 1\ntitle: Example\nauthor: Author\nchapters:\n");
        for(int i=0;i<8;i++){
            b.append("  - era: ").append(i).append("\n    name: Chapter\n    subtitle: Sample\n    pages: [Test]\n");
            if(i>0 && i<7) b.append("    sites: [example]\n");
        }
        return b.toString();
    }
    String manuscript(boolean ready) {
        return "format: 1\ntitle: Example\nauthor: Author\nseals:\n  clue: " +(ready?"example":"pending")+
                "\nending-ready: "+ready+"\nleaves:\n  - name: Leaf\n    pages:\n      - '〔clue|"+(ready?"ABC":"███")+
                "〕\u0020〔all|"+(ready?"XYZ":"███")+"〕'\n";
    }
    @Test void noBundledStoriesAndReloadPersistsProgress() throws Exception {
        var h=new HistoryStore(dir);
        h.init(catalog,msg -> fail(msg));
        assertNull(h.get());
        assertFalse(Files.exists(dir.resolve("history.yml")));
        Files.writeString(dir.resolve("history.yml"),history());
        h.reload(catalog,true);
        var state=new Archive(dir.resolve("data"));
        var a=UUID.randomUUID();
        assertTrue(h.get().read(state,a,0).isPresent());
        assertTrue(h.get().read(state,a,1).isEmpty());
        state.explore(a,"example",10);
        assertEquals(6,h.get().unlock(catalog,state,a).size());
        state.flush();
        Files.writeString(dir.resolve("history.yml"),"bad");
        var after=new HistoryStore(dir);
        after.init(catalog,msg -> {});
        assertNotNull(after.get());
        assertTrue(after.get().read(new Archive(dir.resolve("data")),a,1).isPresent());
    }
    @Test void manuscriptNeverSendsLockedTextAndPendingOnlyContainsBlocks() throws Exception {
        var plain=PlainTextComponentSerializer.plainText();
        var book=LostBook.parse(manuscript(true));
        var data=new Archive(dir.resolve("data"));
        var a=UUID.randomUUID();
        String before=plain.serialize(book.render(catalog,data,a).pages().getFirst());
        assertFalse(before.contains("ABC"));
        assertFalse(before.contains("XYZ"));
        data.explore(a,"example",10);
        String after=plain.serialize(book.render(catalog,data,a).pages().getFirst());
        assertTrue(after.contains("ABC"));
        assertTrue(after.contains("XYZ"));
        var reserved=LostBook.parse(manuscript(false));
        assertTrue(plain.serialize(reserved.render(catalog,data,a).pages().getFirst()).contains("███"));
        assertThrows(IllegalArgumentException.class,()->LostBook.parse(manuscript(false).replace("███","ABC")));
        var store=new LostStore(dir);
        store.init(catalog,msg -> fail(msg));
        assertNull(store.get());
        Files.writeString(dir.resolve("lost-book.yml"),manuscript(true));
        store.reload(catalog,true);
        assertEquals(1,store.get().live());
        Files.writeString(dir.resolve("lost-book.yml"),"bad");
        assertThrows(Exception.class,()->store.reload(catalog,true));
        assertEquals(1,store.get().live());
    }
}
