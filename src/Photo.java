package agent;

import com.google.gson.*;
import net.minecraft.client.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;

class Photo {
    static Vec3 vector(JsonArray v){
        return new Vec3(v.get(0).getAsDouble(),v.get(1).getAsDouble(),v.get(2).getAsDouble());
    }
    static void capture(ServerLevel world, JsonObject a, CompletableFuture<Object> reply){
        render(world,a,reply,null);
    }
    static void render(ServerLevel world, JsonObject a, CompletableFuture<Object> reply, com.mojang.blaze3d.pipeline.TextureTarget target){
        Minecraft m=Minecraft.getInstance();
        m.execute(()->{
            try{
                if(m.player==null || m.level==null || m.getSingleplayerServer()!=world.getServer()
                    || m.level.dimension()!=world.dimension() || world.getServer().isPublished())throw new IllegalStateException("World changed");
                var r=m.gameRenderer;
                var cam=r.mainCamera();
                var prev=cam.entity();
                var type=m.options.getCameraType();
                var hit=m.hitResult; var cross=m.crosshairPickEntity;
                boolean remote=a.has("eye");
                if(remote){
                    var eye=vector(a.getAsJsonArray("eye"));var look=vector(a.getAsJsonArray("look"));
                    if(!m.level.isLoaded(net.minecraft.core.BlockPos.containing(eye))||
                       !m.level.isLoaded(net.minecraft.core.BlockPos.containing(look))){
                        FarView.request(world,eye,look,reply,target);
                        return;
                    }
                }
                try{
                    if(remote){
                        Vec3 eye=vector(a.getAsJsonArray("eye"));
                        Vec3 d=vector(a.getAsJsonArray("look")).subtract(eye);
                        Connection.check(Double.isFinite(eye.length()) && d.length()>0 && Double.isFinite(d.length()),"Invalid camera");
                        Connection.check(m.level.isLoaded(net.minecraft.core.BlockPos.containing(eye)), "Camera chunk is not rendered by the client");
                        var proxy=new ArmorStand(m.level,eye.x,eye.y-m.player.getEyeHeight(),eye.z);
                        proxy.snapTo(eye.x,eye.y-m.player.getEyeHeight(),eye.z,
                            (float)Math.toDegrees(Math.atan2(-d.x,d.z)),(float)-Math.toDegrees(Math.atan2(d.y,d.horizontalDistance())));
                        proxy.yHeadRot=proxy.yHeadRotO=proxy.getYRot();
                        m.options.setCameraType(CameraType.FIRST_PERSON);
                        cam.setEntity(proxy);cam.enablePanoramicMode();
                        r.update(DeltaTracker.ONE);
                        r.extract(DeltaTracker.ONE,true);
                        r.renderLevel();
                    }
                    if(target!=null){
                        Screenshot.takeScreenshot(r.mainRenderTarget(),img->{
                            try(img; var small=new com.mojang.blaze3d.platform.NativeImage(480,270,false)){
                                var pixels=img.getPixelBytes();
                                var dest=small.getPixelBytes();
                                for(int y=0;y<270;y++){
                                    int sy=(y*img.getHeight()+img.getHeight()/2)/270;
                                    for(int x=0;x<480;x++){
                                        int sx=(x*img.getWidth()+img.getWidth()/2)/480;
                                        int off=(y*480+x)*4;
                                        dest.putInt(off,pixels.getInt((sy*img.getWidth()+sx)*4));
                                        dest.put(off+3,(byte)255);
                                    }
                                }
                                small.writeToGpuTexture(com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder(),target.getColorTexture());
                                reply.complete(true);
                            }catch(Exception e){e.printStackTrace();reply.complete(false);}
                        });
                        return;
                    }
                    Screenshot.takeScreenshot(r.mainRenderTarget(),img->{
                        Thread.startVirtualThread(()->{
                            try(img){
                                var tmp=Files.createTempFile("agent-photo-", ".png");
                                try{
                                    img.writeToFile(tmp);
                                    reply.complete(Map.of("png",Base64.getEncoder().encodeToString(Files.readAllBytes(tmp))));
                                }finally{Files.deleteIfExists(tmp);}
                            }catch(Exception e){reply.complete(Map.of("error",e.toString()));}
                        });
                    });
                }finally{
                    if(remote){
                        try {
                            // End this off-screen submission before another camera (or the main
                            // frame) reuses the Vulkan cloud and level ring buffers.
                            com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().submit();
                        } finally {
                            cam.disablePanoramicMode();cam.setEntity(prev);m.options.setCameraType(type);
                        }
                        r.update(DeltaTracker.ONE);
                        m.hitResult=hit;m.crosshairPickEntity=cross;
                    }
                }
            }catch(Exception e){e.printStackTrace();reply.complete(Map.of("error",e.toString()));}
        });
    }
}





