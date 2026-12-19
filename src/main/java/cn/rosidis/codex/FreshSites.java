package cn.rosidis.codex;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Coordinate-only activity and sale records, shared across players and entry aliases.
 * Existing progress.properties entries are read without rewriting them.
 * Loading a chunk or indexing a structure is not evidence of a player visit.
 */
final class FreshSites {
    static final int PAD=10;
    static final String SOLD="fresh.sold.", USED="fresh.used.";
    private record Zone(UUID world,int x,int z){}
    private final Set<Zone> occupied=ConcurrentHashMap.newKeySet(),sold=ConcurrentHashMap.newKeySet();

    synchronized void loaded(UUID world,int x,int z) {
        occupied.add(new Zone(world,x>>2,z>>2));
    }

    void sold(Archive.Site site) {
        sold.add(new Zone(site.world(),site.cx()>>6,site.cz()>>6));
    }

    static String key(Archive.Site site) {
        return site.world()+"/"+site.cx()+"/"+site.cz();
    }

    void restore(String key) {
        boolean sale=key.startsWith(SOLD), used=key.startsWith(USED);
        if(sale || used) {
            String[] f=key.substring((sale?SOLD:USED).length()).split("/");
            if(f.length!=3)throw new IllegalArgumentException("寻迹存档缺少坐标");
            UUID world=UUID.fromString(f[0]);
            (sale?sold:occupied).add(new Zone(world,Integer.parseInt(f[1])>>6,Integer.parseInt(f[2])>>6));
            return;
        }
        int marker=key.indexOf(".site.");
        if(marker<0)return;
        int sep=key.indexOf('.',marker+6);
        if(sep<0)return;
        // Standard visits end with world UUID / x / y / z. External IDs may use other formats.
        String[] fields=key.substring(sep+1).split("/");
        if(fields.length<4)return;
        int n=fields.length;
        try {
            loaded(UUID.fromString(fields[n-4]),Integer.parseInt(fields[n-3])>>4,
                    Integer.parseInt(fields[n-1])>>4);
        }catch(IllegalArgumentException ignored){}
    }

    boolean clear(Archive.Site site) {
        int x=site.cx()>>4,z=site.cz()>>4;
        for(int a=(x-PAD)>>2;a<=(x+PAD)>>2;a++)
            for(int b=(z-PAD)>>2;b<=(z+PAD)>>2;b++){
                Zone zone=new Zone(site.world(),a,b);
                if(occupied.contains(zone)||sold.contains(zone))return false;
            }
        return true;
    }
}
