package agent;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.*;

final class EditViews {
    static final Path config=FabricLoader.getInstance().getConfigDir().resolve("agent-views.properties");
    static volatile boolean enabled;
    static int duration=5,limit=2;
    static final class View {
        long id,until,last,finished;
        String title;
        BlockPos pos;
        Vec3 focus;
        int percent;
        boolean valid,busy;
        TextureTarget target;
    }
    static final View[] views={new View(),new View(),new View(),new View()};
    record Update(long id,String title,BlockPos pos,int total,int left){}
    static final ConcurrentLinkedQueue<Update> updates=new ConcurrentLinkedQueue<>();
    static void reset(){updates.clear();updates.offer(new Update(0,"",BlockPos.ZERO,0,0));}
    static void publish(long id,String title,BlockPos pos,int total,int left){
        if(enabled)updates.offer(new Update(id,title,pos,total,left));
    }
    static void init(){
        if(Files.exists(config))try(var file=Files.newInputStream(config)){
            var p=new Properties();p.load(file);
            TaskPanel.mode(p.getProperty("taskPanel","auto"));
            enabled=Boolean.parseBoolean(p.getProperty("enabled","false"));
            limit=Math.clamp(Integer.parseInt(p.getProperty("views","2")),1,4);
            duration=Math.clamp(Integer.parseInt(p.getProperty("seconds","5")),2,12);
        }catch(Exception e){enabled=false;}
        var key=KeyMappingHelper.registerKeyMapping(new KeyMapping("AI Agent settings",com.mojang.blaze3d.platform.InputConstants.KEY_F8,KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(mc->{
            if(key.consumeClick()&&mc.gui.screen()==null)mc.gui.setScreen(new Settings());
            tick(mc);
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("ai_agent_connection","edit_views"),EditViews::draw);
    }
    static void save(){
        try{Files.writeString(config,"taskPanel="+TaskPanel.mode()+"\nenabled="+enabled+"\nviews="+limit+"\nseconds="+duration+"\n");}
        catch(Exception e){e.printStackTrace();}
        reset();
    }
    static final class Settings extends Screen {
        Settings(){super(Component.literal("AI Agent Connection"));}
        void option(int dy,java.util.function.Supplier<String> name,Runnable change){
            addRenderableWidget(Button.builder(Component.literal(name.get()),b->{
                change.run();save();b.setMessage(Component.literal(name.get()));
            }).bounds(width/2-100,height/2+dy,200,20).build());
        }
        protected void init(){
            option(-56,()->"Live edit views  "+(enabled?"ON":"OFF"),()->enabled=!enabled);
            option(-32,()->"Maximum views  "+limit,()->limit=limit%4+1);
            option(-8,()->"Keep after edit  "+duration+"s",()->duration=duration>=10?3:duration<5?5:10);
            option(16,()->"Task list  "+TaskPanel.mode().toUpperCase(Locale.ROOT),TaskPanel::cycle);
            option(44,()->"Done",this::onClose);
        }
        public void extractRenderState(GuiGraphicsExtractor g){
            super.extractRenderState(g);
            g.centeredText(font,"AI Agent Connection",width/2,height/2-72,0xffffffff);
        }
    }
    static boolean previewScheduled;
    static int nextView;
    static void tick(Minecraft mc){
        long now=System.currentTimeMillis();
        if(!enabled||mc.level==null||mc.player==null||mc.getSingleplayerServer()==null){
            updates.clear();for(var v:views)v.until=0;return;
        }
        for(Update u;(u=updates.poll())!=null;){
            if(u.id==0){for(var v:views)v.until=0;continue;}
            View pick=null;
            for(int i=0;i<limit;i++){
                var v=views[i];
                if(v.id==u.id&&v.until>now){pick=v;break;}
                if(pick==null||v.until<pick.until)pick=v;
            }
            if(pick.id!=u.id||pick.until<=now){
                pick.id=u.id;pick.last=0;pick.focus=null;pick.valid=false;
            }
            pick.title=u.title;pick.pos=u.pos;
            pick.percent=100*(u.total-u.left)/u.total;
            pick.finished=u.left==0?now:0;
            pick.until=now+(u.left==0?duration*1000:32000);
        }
        if(mc.gui.screen()!=null||mc.isPaused()||previewScheduled)return;
        for(int offset=0;offset<limit;offset++){
            int i=(nextView+offset)%limit;
            View v=views[i];
            if(v.busy||v.until<=now||now-v.last<160||v.finished!=0&&v.last>v.finished+650)continue;
            v.last=now;
            boolean distant=!mc.level.isLoaded(v.pos);
            Vec3 point=Vec3.atCenterOf(v.pos);
            if(v.focus==null||v.focus.distanceTo(point)>12)v.focus=point;
            else v.focus=v.focus.lerp(point,.48);
            Vec3 eye=v.focus.add(7,6,9);
            for(int n=0;!distant&&n<8;n++){
                double angle=.75+n*.785398;
                Vec3 candidate=v.focus.add(10*Math.sin(angle),6,10*Math.cos(angle));
                var pos=BlockPos.containing(candidate);
                if(!mc.level.isLoaded(pos)||!mc.level.isEmptyBlock(pos))continue;
                boolean clear=true;
                for(int j=1;j<10;j++)if(!mc.level.isEmptyBlock(BlockPos.containing(candidate.lerp(v.focus,j*.1)))){clear=false;break;}
                if(clear){eye=candidate;break;}
            }
            distant|=!mc.level.isLoaded(BlockPos.containing(eye));
            if(v.target==null)v.target=new TextureTarget("Agent preview "+i,480,270,GpuFormat.RGBA8_UNORM,null);
            var a=new JsonObject();
            a.add("eye",Connection.G.toJsonTree(new double[]{eye.x,eye.y,eye.z}));
            a.add("look",Connection.G.toJsonTree(new double[]{v.focus.x,v.focus.y,v.focus.z}));
            var reply=new CompletableFuture<Object>();
            v.busy=true;
            previewScheduled=true;
            nextView=(i+1)%limit;
            Photo.render(mc.getSingleplayerServer().getLevel(mc.level.dimension()),a,reply,v.target);
            long id=v.id;
            boolean far=distant;
            reply.whenComplete((result,error)->mc.execute(()->{
                v.busy=false;
                if(v.id==id&&Boolean.TRUE.equals(result)){
                    if(far&&!v.valid&&v.finished!=0)v.until=Math.max(v.until,System.currentTimeMillis()+duration*1000L);
                    v.valid=true;
                }
            }));
            break;
        }
    }
    static void draw(GuiGraphicsExtractor g){
        if(!enabled)return;
        var mc=Minecraft.getInstance();
        if(mc.gameRenderer.mainCamera().isPanoramicMode())return;
        // Several client ticks may occur between normal HUD frames.
        previewScheduled=false;
        if(mc.gui.screen()!=null)return;
        long now=System.currentTimeMillis();
        for(int i=0;i<limit;i++){
            var v=views[i];long left=v.until-now;
            if(left<=0)continue;
            int w=Math.min(184,Math.max(76,g.guiWidth()/4)),h=w*9/16;
            int x=(i%2==0?g.guiWidth()-w-8:8),y=i<2?8:g.guiHeight()-h-24;
            if(left<350)x+=(int)((i%2==0?1:-1)*(w+12)*(1-left/350.0));
            int accent=v.finished==0?0xffffb445:0xff62e3b2;
            g.fill(x-2,y-2,x+w+2,y+h+15,0xee10151c);
            if(v.valid)g.blit(v.target.getColorTextureView(),RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),x,y,x+w,y+h,0,1,0,1);
            else g.centeredText(mc.font,"Out of view",x+w/2,y+h/2-4,0xffdddddd);
            g.fill(x,y+h,x+w*v.percent/100,y+h+1,accent);
            g.text(mc.font,mc.font.plainSubstrByWidth(v.title,w-36),x+2,y+h+4,0xffeeeeee,false);
            String text=v.finished==0?v.percent+"%":"Done";
            g.text(mc.font,text,x+w-2-mc.font.width(text),y+h+4,accent,false);
        }
    }
}




