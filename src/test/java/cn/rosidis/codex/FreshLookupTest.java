package cn.rosidis.codex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class FreshLookupTest {
    @TempDir Path dir;
    final UUID world=UUID.randomUUID();
    Archive.Site site(int x,int z){return Archive.Site.point(world,"example",x,64,z,0);}

    @Test void recordsSurviveRestartAndRegistrationAloneDoesNotBlock() throws Exception {
        Archive a=new Archive(dir);
        var registered=site(5000,5000);
        var visited=site(-1000,-1000);
        var used=site(3000,-3000);
        var sold=site(-5000,5000);
        assertTrue(a.add(registered));
        assertTrue(a.freshness.clear(registered));
        assertEquals(List.of(registered),a.registered(world,"example",0,0));
        UUID player=UUID.randomUUID();
        a.visit(player,"example",world+"/"+visited.cx()+"/64/"+visited.cz());
        a.used(world,used.cx(),used.cz());
        assertEquals(Archive.Checkout.SOLD,a.sell(sold,player,100000,0,()->true));
        a.flush();
        Archive b=new Archive(dir);
        assertTrue(b.freshness.clear(registered));
        assertTrue(b.registered(registered));
        for(var s:List.of(visited,used,sold)){
            assertFalse(b.freshness.clear(s));
            assertEquals(Archive.Checkout.UNAVAILABLE,b.sell(s,UUID.randomUUID(),200000,0,()->{fail("charged");return true;}));
        }
        assertTrue(b.freshness.clear(Archive.Site.point(UUID.randomUUID(),"example",sold.cx(),64,sold.cz(),0)));
        assertEquals(1,b.visits(player,"example"));
    }

    @Test void oneBuyerAndNoPartialPurchase() throws Exception {
        var a=new Archive(dir);
        var target=site(2000,3000);
        var unpaid=site(-2000,-3000);
        var buyer=UUID.randomUUID();
        assertEquals(Archive.Checkout.INSUFFICIENT,a.sell(unpaid,buyer,100000,0,()->false));
        assertEquals(0,a.last(buyer));
        assertTrue(a.freshness.clear(unpaid));
        var charges=new AtomicInteger();
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(24)){
            var jobs=new ArrayList<Future<Archive.Checkout>>();
            for(int i=0;i<24;i++)jobs.add(pool.submit(()->{
                start.await();
                return a.sell(target,UUID.randomUUID(),100000,0,()->{charges.incrementAndGet();return true;});
            }));
            start.countDown();
            int winners=0;
            for(var f:jobs)if(f.get(5,TimeUnit.SECONDS)==Archive.Checkout.SOLD)winners++;
            assertEquals(1,winners);
            assertEquals(1,charges.get());
        }
    }

    @Test void firstMissProbesBeyondInitialGridAndNoPrivateKeyRules() {
        var origin=new NativeSearch.Origin(world,0,0);
        var keys=List.of("example:site","other:site");
        assertEquals(keys,NativeSearch.variants(keys,org.bukkit.World.Environment.NORMAL));
        var first=NativeSearch.wave(origin,keys,Map.of("example:site",72,"other:site",72),Map.of(),32,0,0);
        var next=NativeSearch.wave(origin,keys,Map.of("example:site",72,"other:site",72),Map.of(),32,1,0);
        assertEquals(4,first.size());
        assertEquals(4,next.size());
        assertNotEquals(first,next);
        for(var p:first) {
            assertTrue(Math.max(Math.abs(p.x()),Math.abs(p.z()))>72*16*32);
            assertTrue(p.radius()<=8);
        }
    }

    @Test void targetWithoutStoredChunkIsEligibleButKnownUsedIsBlocked() throws Exception {
        var region=Files.createDirectory(dir.resolve("region"));
        Files.write(region.resolve("r.0.0.mca"),new byte[8192]);
        var target=site(100,100);
        var path=new RegionEvidence.WorldPath(dir,"");
        var freshness=new FreshSites();
        var hits=List.of(new NativeSearch.Hit(target,"example:site"));
        assertEquals(1,NativeSearch.inspect(path,hits,freshness).eligible().size());
        freshness.loaded(world,target.cx()>>4,target.cz()>>4);
        var verify=NativeSearch.inspect(path,hits,freshness);
        assertTrue(verify.eligible().isEmpty());
        assertEquals(1,verify.used());
    }
}
