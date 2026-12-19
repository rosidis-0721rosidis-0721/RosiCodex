package cn.rosidis.codex;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import java.util.logging.Level;

/** All live Bukkit access stays on the entity scheduler. Only immutable snapshots go to disk checks. */
final class NativeSearch {
    private final RosiCodex app;
    private final AtomicBoolean occupied=new AtomicBoolean();
    private final AtomicLong lastFailure=new AtomicLong();
    private final ConcurrentMap<UUID, Long> attempts=new ConcurrentHashMap<>();
    static final int EXTRA=8, MAX_KEYS=8, BATCH=4;
    private static final long TIMEOUT=30_000L;
    private final AtomicInteger sequence=new AtomicInteger();
    NativeSearch(RosiCodex app){this.app=app;}

    record Origin(UUID world,int x,int z) {
        boolean matches(UUID w,int px,int pz){return world.equals(w)&&x==px&&z==pz;}
        boolean matches(Location loc){return loc.getWorld()!=null&&matches(loc.getWorld().getUID(),loc.getBlockX(),loc.getBlockZ());}
    }
    record Offer(Origin origin,Archive.Site target,boolean nativePoint) {
        boolean validAt(UUID w,int x,int z){return origin.matches(w,x,z);}
        long blocks(){return Math.round(Math.sqrt(target.distance(origin.x,origin.z)));}
        boolean atTarget(){return target.distance(origin.x,origin.z)==0;}
        String coordinates(){return nativePoint ? "X "+target.cx()+"  Z "+target.cz():target.coords();}
    }
    record Probe(String key,int x,int z,int radius){}
    record Hit(Archive.Site point,String key){}
    record Verified(List<Hit> eligible,int used,int active,int unknown){}
    static List<String> variants(List<String> keys,World.Environment environment) {
        return keys.stream().distinct().toList();
    }
    static Offer closest(Origin o,String entry,List<Archive.Site> sites) {
        Archive.Site best=null;
        double distance=Double.POSITIVE_INFINITY;
        for(var s:sites) {
            if(!s.world().equals(o.world)||!s.entry().equals(entry)) continue;
            double d=s.distance(o.x,o.z);
            if(d<distance){best=s;distance=d;}
        }
        return best==null?null:new Offer(o,best,true);
    }
    boolean inside(Player player,Catalog.Entry entry){
        var l=player.getLocation();
        int x=l.getBlockX(),y=l.getBlockY(),z=l.getBlockZ();
        for(var s:app.archive.local(l.getWorld().getUID(),x,z))
            if(s.entry().equals(entry.id()) && s.contains(x,y,z))return true;
        return false;
    }
    static boolean insideBorder(World world, Archive.Site site){
        return site.world().equals(world.getUID()) && world.getWorldBorder().isInside(
            new Location(world,site.cx()+0.5,site.cy(),site.cz()+0.5));
    }
    private static boolean admissible(Player p,Catalog catalog,Catalog.Entry entry,Origin origin,
                                      long deadline,RosiCodex plugin){
        return p.isOnline() && plugin.catalog==catalog && System.currentTimeMillis()<deadline
            && catalog.entries.get(entry.id())==entry && origin.matches(p.getLocation())
            && catalog.location(entry).accepts(p.getWorld().getEnvironment());
    }
    private static boolean free(Player p){
        return p.getOpenInventory().getTopInventory().getType()==InventoryType.CRAFTING;
    }
    private static RegionEvidence.WorldPath worldPath(World world) {
        return new RegionEvidence.WorldPath(world.getWorldFolder().toPath(),switch(world.getEnvironment()){
            case NORMAL -> "";
            case NETHER -> "DIM-1";
            case THE_END -> "DIM1";
            default -> throw new IllegalArgumentException("无法核验该世界的区块存档");
        });
    }
    private void log(String id,Throwable ex) {
        long now=System.currentTimeMillis(),before=lastFailure.get();
        if(now-before>30_000 && lastFailure.compareAndSet(before,now))
            app.getLogger().log(Level.WARNING,"寻迹或存档核验失败 · "+id,ex);
    }

    /** Selection and payment both call this same gate. Unknown entries never authorize payment. */
    static Verified inspect(RegionEvidence.WorldPath world,List<Hit> input,FreshSites records) throws java.io.IOException {
        int used=0,active=0,unknown=0;
        List<Hit> ok=new ArrayList<>();
        java.nio.file.Path region=null;
        for(Hit h:input){
            if(!records.clear(h.point())) {used++;continue;}
            if(region==null)region=RegionEvidence.region(world);
            switch(RegionEvidence.check(region,h.point())){
                case ABSENT,QUIET -> ok.add(h);
                case ACTIVE -> active++;
                case UNKNOWN -> unknown++;
            }
        }
        return new Verified(List.copyOf(ok),used,active,unknown);
    }
    private void verify(Player p,RegionEvidence.WorldPath world,List<Hit> hits,
                        Consumer<Verified> receive,Runnable retired) {
        var scheduler=p.getScheduler();
        var records=app.archive.freshness;
        List<Hit> immutable=List.copyOf(hits);
        String id=immutable.getFirst().point().entry();
        app.getServer().getAsyncScheduler().runNow(app, t -> {
            Verified results=null;
            try {results=inspect(world,immutable,records);}
            catch(Exception|LinkageError ex){log(id,ex);}
            Verified reply=results;
            try {
                if(scheduler.run(app,task->receive.accept(reply),retired)==null)retired.run();
            }catch(RuntimeException|LinkageError ex){retired.run();log(id,ex);}
        });
    }

    // Each wave has a different bearing and distance. Never enlarge the radius of an individual
    // supplemental locate beyond 8. The only world lookups are spaced out by the entity scheduler.
    static List<Probe> wave(Origin origin,List<String> keys,Map<String,Integer> spacings,
                            Map<String,Double> nearest,int radius,int round,int seed) {
        if(keys.isEmpty()||radius<=0||round<0||round>=EXTRA/BATCH)return List.of();
        var result=new ArrayList<Probe>(BATCH);
        for(int i=0;i<BATCH;i++) {
            int n=round*BATCH+i;
            String key=keys.get(Math.floorMod(seed+n,keys.size()));
            long spacing=16L*Math.clamp((long)spacings.getOrDefault(key,96),8,512);
            double d=nearest.getOrDefault(key,0.0);
            double base=Math.max(spacing*1.75, d*1.25+384.0);
            // The outer wave reaches a different set of grids even on repeated misses.
            double angle=i*Math.PI/2+round*Math.PI/4+Math.floorMod(seed,32)*0.37085;
            double vx=Math.cos(angle),vz=Math.sin(angle);
            // A miss in an entire random-spread square must not just re-scan its interior.
            // When hits existed, try close to the player first, then cover a wider ring.
            double span=nearest.isEmpty()
                ? Math.min(98304.0,spacing*(radius+1.0+round*3))
                : Math.min(32768.0,round==0 ? Math.max(512,base) : Math.max(8.0*spacing,base*2.6));
            double factor=span/Math.max(Math.abs(vx),Math.abs(vz));
            int x=origin.x+(int)Math.round(factor*vx);
            int z=origin.z+(int)Math.round(factor*vz);
            result.add(new Probe(key,x,z,Math.min(radius,8)));
        }
        return List.copyOf(result);
    }

    void begin(Player p,Catalog.Entry entry,Consumer<Offer> quote){
        if(inside(p,entry)){p.sendMessage("你已在这类遗迹内，未扣费。");return;}
        var version=app.catalog;
        var at=p.getLocation();
        var world=at.getWorld();
        var origin=new Origin(world.getUID(),at.getBlockX(),at.getBlockZ());
        var keys=variants(entry.keys(),world.getEnvironment());
        boolean savedOnly=version.locateRadius==0 || keys.isEmpty();
        if(!savedOnly && keys.size()>MAX_KEYS){p.sendMessage("结构配置超过单次寻迹上限（8），未扣费。");return;}
        long now=System.currentTimeMillis(),deadline=now+TIMEOUT;
        if(attempts.getOrDefault(p.getUniqueId(),0L)>now){p.sendMessage("请稍后再寻迹，未扣费。");return;}
        if(!occupied.compareAndSet(false,true)){p.sendMessage("另一项寻迹正在进行，请稍后重试，未扣费。");return;}
        class Job {
            final AtomicBoolean done=new AtomicBoolean();
            final Set<Archive.Cell> seen=new HashSet<>();
            final Set<Probe> attempted=new HashSet<>();
            final List<Hit> hits=new ArrayList<>();
            final ArrayDeque<Probe> queue=new ArrayDeque<>();
            final List<String> registered=new ArrayList<>();
            final Map<String,Double> nearest=new HashMap<>();
            final int seed=sequence.getAndIncrement();
            int waves,calls,duplicates,border,used,activeChunks,unknown,invalid,atOrigin;
            void release(){if(done.compareAndSet(false,true))occupied.set(false);}
            void stop(String msg){release();if(p.isOnline())p.sendMessage(msg+"，未扣费。");}
            void fail(Throwable failure){release();log(entry.id(),failure);if(p.isOnline())p.sendMessage("本次寻迹发生异常，未扣费。");}
            boolean active(){
                if(done.get())return false;
                if(!admissible(p,version,entry,origin,deadline,app)){
                    stop(System.currentTimeMillis()>=deadline?"寻迹超时":"位置或配置已变化");return false;
                }
                if(!free(p)){stop("已打开其他界面，寻迹取消");return false;}
                return true;
            }
            void schedule(){
                if(p.getScheduler().runDelayed(app,t->step(),this::release,3)==null)release();
            }
            Location start(Probe probe){
                int dx=probe.x-origin.x,dz=probe.z-origin.z;
                // Keep offset probes inside smaller borders without issuing extra world searches.
                for(int i=0;i<10;i++){
                    int x=origin.x+dx,z=origin.z+dz;
                    var loc=new Location(world,x+0.5,at.getY(),z+0.5);
                    if(Math.abs((long)x)<29999984L&&Math.abs((long)z)<29999984L&&world.getWorldBorder().isInside(loc)){
                        var id=new Probe(probe.key,x,z,0);
                        if(attempted.add(id))return loc;
                        return null;
                    }
                    dx/=2;dz/=2;
                    if(Math.abs(dx)+Math.abs(dz)<64)break;
                }
                border++;return null;
            }
            void probe(Probe probe) {
                var id=NamespacedKey.fromString(probe.key);
                var type=id==null?null:Registry.STRUCTURE.get(id);
                if(type==null){invalid++;return;}
                if(!registered.contains(probe.key))registered.add(probe.key);
                var center=start(probe);
                if(center==null)return;
                calls++;
                var result=world.locateNearestStructure(center,type,probe.radius,false);
                if(result==null)return;
                if(!id.toString().equals(result.getStructure().key().asString())){invalid++;return;}
                var found=result.getLocation();
                if(found.getWorld()==null||!origin.world.equals(found.getWorld().getUID())||
                    !world.getWorldBorder().isInside(found)){border++;return;}
                int x=found.getBlockX(),z=found.getBlockZ();
                if(!seen.add(new Archive.Cell(origin.world,x>>4,z>>4))){duplicates++;return;}
                var site=Archive.Site.point(origin.world,entry.id(),x,found.getBlockY(),z,0);
                double d=site.distance(origin.x,origin.z);
                nearest.merge(probe.key,Math.sqrt(d),Math::min);
                if(d==0){atOrigin++;return;}
                if(!app.archive.freshness.clear(site)){used++;return;}
                hits.add(new Hit(site,probe.key));
            }
            void step(){
                try{
                    if(!active())return;
                    probe(queue.removeFirst());
                    if(!queue.isEmpty()){schedule();return;}
                    if(hits.isEmpty()){next();return;}
                    verify(p,worldPath(world),hits,this::choose,this::release);
                }catch(RuntimeException|LinkageError ex){fail(ex);}
            }
            void next(){
                if(!active())return;
                hits.clear();
                if(!savedOnly && !registered.isEmpty() && waves<EXTRA/BATCH) {
                    queue.addAll(wave(origin,registered,version.spacingByKey,nearest,
                        version.locateRadius,waves++,seed));
                    if(!queue.isEmpty()){schedule();return;}
                }
                String reason;
                if(savedOnly && used==0 && activeChunks==0 && unknown==0)reason="没有可核验的登记地点";
                else if(!savedOnly && registered.isEmpty())reason="此世界未注册对应结构，请联系管理员检查建筑包";
                else if(unknown>0)reason="部分目标存档无法核验，未找到其他合适遗迹";
                else if(used>0||activeChunks>0)reason="没有合适遗迹（探索或已售 "+used+" 处，目标区块有活动 "+activeChunks+" 处）";
                else if(atOrigin>0)reason="仅找到脚下的遗迹";
                else if(border>0)reason="世界边界内没有找到合适的遗迹";
                else if(invalid>0)reason="未找到遗迹，部分结构 ID 无效或不匹配";
                else reason="本次原版定位没有返回遗迹，可换个位置再试";
                stop(reason);
                app.getLogger().info("寻迹无报价 · "+entry.id()+" · 调用 "+calls+" · 不同地点 "+seen.size()
                    +" · 重复 "+duplicates+" · 探索或已售 "+used+" · 目标区块有活动 "+activeChunks
                    +" · 存档未知 "+unknown+" · 边界或世界不符 "+border+" · 结构异常 "+invalid+" · 原地 "+atOrigin);
            }
            void choose(Verified checked){
                try{
                    if(!active())return;
                    if(checked==null){stop("无法读取该世界的区块存档，请联系管理员");return;}
                    used+=checked.used;activeChunks+=checked.active;unknown+=checked.unknown;
                    var ready=new ArrayList<Archive.Site>();
                    for(Hit h:checked.eligible){
                        if(!app.archive.freshness.clear(h.point))used++;
                        else if(!insideBorder(world,h.point))border++;
                        else ready.add(h.point);
                    }
                    var offer=closest(origin,entry.id(),ready);
                    if(offer==null){next();return;}
                    if(inside(p,entry)||offer.atTarget()){stop("已在目标附近");return;}
                    release();
                    quote.accept(savedOnly ? new Offer(offer.origin,offer.target,false) : offer);
                }catch(RuntimeException|LinkageError ex){fail(ex);}
            }
        }
        try{
            var job=new Job();
            attempts.entrySet().removeIf(it->it.getValue()<=now);
            attempts.put(p.getUniqueId(),now+5000L);
            p.sendMessage("正在查找无探索记录的遗迹，请暂时站在原地。");
            if(savedOnly) {
                for(var site:app.archive.registered(origin.world,entry.id(),origin.x,origin.z)) {
                    if(!insideBorder(world,site) || site.distance(origin.x,origin.z)==0) continue;
                    if(!app.archive.freshness.clear(site)){job.used++;continue;}
                    job.hits.add(new Hit(site,""));
                    if(job.hits.size()>=MAX_KEYS)break;
                }
                if(job.hits.isEmpty())job.next();
                else verify(p,worldPath(world),job.hits,job::choose,job::release);
            } else {
                for(String key:keys)job.queue.add(new Probe(key,origin.x,origin.z,version.locateRadius));
                job.schedule();
            }
        }catch(RuntimeException|LinkageError ex){occupied.set(false);log(entry.id(),ex);p.sendMessage("寻迹启动失败，未扣费。");}
    }
    void recheck(Player p,Catalog.Entry e,Offer offer,Catalog version,long deadline,Runnable purchase){
        Archive.Site target=offer.target;
        try{
            if(!target.entry().equals(e.id())||!app.archive.freshness.clear(target)
               || (!offer.nativePoint && !app.archive.registered(target))){
                p.sendMessage("该遗迹已被探索或坐标已售出，未扣费。");return;
            }
            p.sendMessage("正在复核目标，请留在原地。");
            verify(p,worldPath(p.getWorld()),List.of(new Hit(target,"")),reply->{
                if(!admissible(p,version,e,offer.origin,deadline,app)||!free(p)
                   ||!insideBorder(p.getWorld(),target)||inside(p,e)||offer.atTarget()){
                    if(p.isOnline())p.sendMessage("报价已失效，请重新寻迹，未扣费。");return;
                }
                if(reply==null||reply.eligible.isEmpty()||!app.archive.freshness.clear(target)){
                    p.sendMessage("目标已变化或无法核验，未扣费。");return;
                }
                // The original menu invokes Archive.sell, which checks again under the sale lock.
                purchase.run();
            },()->{});
        }catch(RuntimeException|LinkageError ex){log(e.id(),ex);p.sendMessage("未能复核目标，未扣费。");}
    }
}
