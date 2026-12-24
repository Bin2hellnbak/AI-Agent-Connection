package agent;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

final class FarView {
    static final TicketType CAMERA=new TicketType(100,TicketType.FLAG_LOADING | TicketType.FLAG_CAN_EXPIRE_IF_UNLOADED);
    static final ArrayBlockingQueue<FarView> queue=new ArrayBlockingQueue<>(5);
    static FarView active;
    static final Semaphore workers=new Semaphore(2);
    final ServerLevel level;
    final Vec3 eye,look;
    final CompletableFuture<Object> result;
    final TextureTarget target;
    final int x0,y0,z0,n;
    final long expiry=System.nanoTime()+8_000_000_000L;
    final List<ChunkPos> chunks=new ArrayList<>();
    final List<ChunkPos> requested=new ArrayList<>();
    final IdentityHashMap<BlockState,Integer> palette=new IdentityHashMap<>();
    int[] cells;
    int part;
    FarView(ServerLevel l,Vec3 e,Vec3 a,CompletableFuture<Object> f,TextureTarget t){
        level=l;eye=e;look=a;result=f;target=t;
        int r=t==null?3:1;
        n=16*(r*2+1);
        int x=((int)Math.floor(a.x)>>4)-r,z=((int)Math.floor(a.z)>>4)-r;
        x0=x*16;z0=z*16;y0=((int)Math.floor(a.y)>>4)*16-16*r;
        for(int i=x;i<=x+2*r;i++)for(int j=z;j<=z+2*r;j++)chunks.add(new ChunkPos(i,j));
    }
    static void request(ServerLevel l,Vec3 e,Vec3 a,CompletableFuture<Object> f,TextureTarget t){
        Connection.check(Double.isFinite(a.length())&&Double.isFinite(e.length())&&a.distanceTo(e)>0&&Math.abs(a.x)<30000000&&Math.abs(a.z)<30000000&&Math.abs(a.y)<2048,"Invalid camera");
        if(!queue.offer(new FarView(l,e,a,f,t)))f.complete(Map.of("error","Distant camera busy"));
    }
    static void reset(){
        if(active!=null){active.release();active.fail("World changed");active=null;}
        for(FarView v;(v=queue.poll())!=null;)v.fail("World changed");
    }
    void fail(String reason){result.complete(Map.of("error",reason));}
    void release(){
        for(var c:requested)level.getChunkSource().removeTicketWithRadius(CAMERA,c,1);
        requested.clear();
    }
    static void tick(ServerLevel l){
        if(active==null)active=queue.poll();
        if(active==null)return;
        var v=active;
        try{
            if(v.level!=l||System.nanoTime()>v.expiry){v.fail("Camera area timed out or world changed");}
            else if(!v.read())return;
        }catch(Exception e){v.fail(e.toString());}
        v.release();active=null;
    }
    boolean read(){
        var src=level.getChunkSource();
        if(cells==null){
            Connection.check(level.getWorldBorder().isWithinBounds(BlockPos.containing(look)),"Outside world border");
            cells=new int[n*n*n];
            for(var cp:chunks){
                if(!level.getWorldBorder().isWithinBounds(new BlockPos(cp.getMinBlockX(),y0,cp.getMinBlockZ())))continue;
                src.addTicketWithRadius(CAMERA,cp,1);requested.add(cp);
            }
        }
        long start=System.nanoTime();
        while(part<requested.size()){
            var cp=requested.get(part);
            var chunk=src.getChunkNow(cp.x(),cp.z());
            if(chunk==null)return false;
            int ox=cp.getMinBlockX()-x0,oz=cp.getMinBlockZ()-z0;
            for(int h=0;h<n;h+=16){
                int index=level.getSectionIndex(y0+h);
                if(index<0||index>=chunk.getSections().length)continue;
                var sec=chunk.getSection(index);if(sec.hasOnlyAir())continue;
                for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                    var state=sec.getBlockState(x,y,z);
                    if(state.isAir()||state.is(Blocks.LIGHT))continue;
                    Integer c=palette.get(state);
                    if(c==null){
                        c=state.getMapColor(level,new BlockPos(x0+ox+x,y0+h+y,z0+oz+z)).col;
                        if(c==0)c=0xaed9ed;
                        if(state.getLightEmission()>8)c|=0x1000000;
                        palette.put(state,c);
                    }
                    cells[ox+x+n*(oz+z+n*(h+y))]=c;
                }
            }
            part++;
            if(System.nanoTime()-start>1800000L)return false;
        }
        if(!workers.tryAcquire())return false;
        Thread.startVirtualThread(()->{try{draw();}catch(Exception e){fail(e.toString());}finally{workers.release();}});
        return true;
    }
    int ray(double dx,double dy,double dz){
        double x=eye.x-x0,y=eye.y-y0,z=eye.z-z0;
        if(Math.abs(dx)<1e-9)dx=1e-9;if(Math.abs(dy)<1e-9)dy=1e-9;if(Math.abs(dz)<1e-9)dz=1e-9;
        int sx=dx<0?-1:1,sy=dy<0?-1:1,sz=dz<0?-1:1;
        double t=Math.max(0,Math.max(((sx>0?0:n)-x)/dx,Math.max(((sy>0?0:n)-y)/dy,((sz>0?0:n)-z)/dz)))+.00001;
        x+=t*dx;y+=t*dy;z+=t*dz;
        int i=(int)Math.floor(x),j=(int)Math.floor(y),k=(int)Math.floor(z);
        double tx=(i+(sx>0?1:0)-x)/dx,ty=(j+(sy>0?1:0)-y)/dy,tz=(k+(sz>0?1:0)-z)/dz;
        double shade=1;
        while(i>=0&&i<n&&j>=0&&j<n&&k>=0&&k<n){
            int c=cells[i+n*(k+n*j)];
            if(c!=0){
                if(c>0xffffff)shade=1;
                else if(j<n-1&&cells[i+n*(k+n*(j+1))]!=0)shade*=.9;
                return ((int)(((c>>16)&255)*shade)<<16)|((int)(((c>>8)&255)*shade)<<8)|(int)((c&255)*shade);
            }
            if(tx<ty&&tx<tz){i+=sx;tx+=sx/dx;shade=sx<0?.88:.73;}
            else if(ty<tz){j+=sy;ty+=sy/dy;shade=sy<0?1:.55;}
            else{k+=sz;tz+=sz/dz;shade=sz>0?.81:.67;}
        }
        return dy>0?0x94c7fa:0xc9e1f2;
    }
    void draw()throws IOException{
        var d=look.subtract(eye).normalize();
        var right=d.horizontalDistance()<1e-6?new Vec3(1,0,0):new Vec3(-d.z,0,d.x).normalize();
        var up=right.cross(d);
        int w=target==null?960:480,h=w*9/16;
        int[] rgb=new int[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double u=1.4*(x+.5-w*.5)/h,v=1.4*(h*.5-y-.5)/h;
            rgb[x+y*w]=ray(d.x+u*right.x+v*up.x,d.y+u*right.y+v*up.y,d.z+u*right.z+v*up.z);
        }
        if(target==null){
            var img=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            img.setRGB(0,0,w,h,rgb,0,w);
            var buf=new ByteArrayOutputStream();ImageIO.write(img,"png",buf);
            result.complete(Map.of("png",Base64.getEncoder().encodeToString(buf.toByteArray()),"renderer","block preview"));return;
        }
        var mc=Minecraft.getInstance();
        mc.execute(()->{
            if(mc.getSingleplayerServer()!=level.getServer()||mc.level==null||mc.level.dimension()!=level.dimension()){fail("World changed");return;}
            try(var img=new NativeImage(w,h,false)){
                var bb=img.getPixelBytes();
                for(int i=0;i<rgb.length;i++){
                    int v=rgb[i];bb.put(4*i,(byte)(v>>16));bb.put(4*i+1,(byte)(v>>8));bb.put(4*i+2,(byte)v);bb.put(4*i+3,(byte)255);
                }
                img.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(),target.getColorTexture());
                result.complete(true);
            }catch(Exception e){fail(e.toString());}
        });
    }
}
