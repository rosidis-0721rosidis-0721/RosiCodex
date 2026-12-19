package cn.rosidis.codex;

import java.nio.file.*;
import java.nio.ByteBuffer;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import static cn.rosidis.codex.TargetChunk.State.*;

final class TargetChunkTest {
    private int count;
    @org.junit.jupiter.api.io.TempDir Path region;
    private static final int X = -35, Z = 32;
    private void check(String test, TargetChunk.State expected) {
        var result = TargetChunk.check(region, X, Z);
        if (result != expected) throw new AssertionError(test + " expected " + expected + " got " + result);
        count++;
    }
    private static void tag(DataOutputStream o, int kind, String name) throws Exception {
        o.writeByte(kind); o.writeUTF(name);
    }
    private static byte[] root(Integer x, Integer z, Long ticks) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try(var out = new DataOutputStream(bytes)) {
            tag(out,10,"");
            tag(out,10,"nested"); tag(out,4,"InhabitedTime"); out.writeLong(12345L);
            tag(out,3,"xPos"); out.writeInt(0);
            tag(out,9,"Sections"); out.writeByte(10); out.writeInt(2);
            for(int k=0;k<2;k++){
                tag(out,1,"Y");out.writeByte(4); tag(out,2,"s");out.writeShort(8);
                tag(out,5,"f");out.writeFloat(1.25f); tag(out,6,"d");out.writeDouble(1.75);
                tag(out,8,"名字");out.writeUTF("a\0例"); tag(out,7,"block");out.writeInt(20);out.write(new byte[20]);
                tag(out,11,"biomes");out.writeInt(2);out.writeInt(1);out.writeInt(2);
                tag(out,12,"height");out.writeInt(1);out.writeLong(2);
                tag(out,9,"empty");out.writeByte(0);out.writeInt(0);
                out.writeByte(0);
            }
            out.writeByte(0);
            if(x!=null){tag(out,3,"xPos");out.writeInt(x);}
            if(z!=null){tag(out,3,"zPos");out.writeInt(z);}
            tag(out,8,"Status");out.writeUTF("minecraft:full");
            if(ticks!=null){tag(out,4,"InhabitedTime");out.writeLong(ticks);}
            out.writeByte(0);
        }
        return bytes.toByteArray();
    }
    private static byte[] compress(byte[] plain,int method) throws Exception {
        if(method!=1 && method!=2)return plain;
        var bytes = new ByteArrayOutputStream();
        try(OutputStream out = method==1 ? new GZIPOutputStream(bytes) : new DeflaterOutputStream(bytes)) {
            out.write(plain);
        }
        return bytes.toByteArray();
    }
    private static final int IDX=4*((X&31)+32*(Z&31));
    private static byte[] mca(byte[] nbt,int kind) throws Exception {
        byte[] data=compress(nbt,kind);
        var buf=ByteBuffer.allocate(12288);
        buf.putInt(IDX,513);
        buf.position(8192);buf.putInt(data.length+1);buf.put((byte)kind);buf.put(data);
        return buf.array();
    }
    @org.junit.jupiter.api.Test
    void chunkFixtures() throws Exception {
        String filename="r.-2.1";
        Path file=region.resolve(filename+".mca");
        check("no region file",ABSENT);
        Files.write(file,new byte[8192]);check("empty region",ABSENT);
        Files.write(file,ByteBuffer.allocate(12288).putInt(IDX+4,513).array());check("neighbor index",ABSENT);
        byte[] quiet=root(X,Z,0L), active=root(X,Z,500L);
        for(int kind=1;kind<=3;kind++){
            Files.write(file,mca(quiet,kind));check("quiet method "+kind,QUIET);
            Files.write(file,mca(active,kind));check("active method "+kind,ACTIVE);
        }
        for (byte[] bad : new byte[][] {root(X+1,Z,0L),root(X,Z-1,0L),root(null,Z,0L),root(X,null,0L),
                      root(X,Z,null),root(X,Z,-1L),Arrays.copyOf(quiet,quiet.length-1),new byte[]{10,0,0,7,0,0,127,-1,-1,-1,0},
                      new byte[]{10,0,0,9,0,0,10,127,-1,-1,-1,0},new byte[]{10,0,0,13,0,0,0},new byte[]{0}}) {
            Files.write(file,mca(bad,3));check("bad root "+count,UNKNOWN);
        }
        for(int kind:new int[]{4,129,130,255}) {
            Files.write(file,mca(quiet,kind));check("unsupported method "+kind,UNKNOWN);
        }
        Files.write(file,new byte[512]);check("short header",UNKNOWN);
        for(int ptr:new int[]{1,257,512,514,-1}){
            Files.write(file,ByteBuffer.wrap(mca(quiet,2)).putInt(IDX,ptr).array());check("bad pointer "+ptr,UNKNOWN);
        }
        for(int len:new int[]{0,-1,4093,Integer.MAX_VALUE}){
            Files.write(file,ByteBuffer.wrap(mca(quiet,2)).putInt(8192,len).array());check("bad length "+len,UNKNOWN);
        }
        for(int kind:new int[]{1,2}){
            byte[] broken=mca(quiet,kind);
            broken[8192+4+ByteBuffer.wrap(broken).getInt(8192)-1]^=1;
            Files.write(file,broken);check("corrupt footer "+kind,UNKNOWN);
        }
        Files.write(file,mca(quiet,2));
        for(String ext:new String[]{".linear",".b_linear",".blinear",".sf",".mcr"}){
            Path alt=region.resolve(filename+ext);Files.write(alt,new byte[16]);
            check("alternate region "+ext, UNKNOWN);Files.delete(alt);
        }
        Files.delete(file);
        Path alt=region.resolve(filename+".linear");Files.write(alt,new byte[16]);check("only linear",UNKNOWN);
    }
}
