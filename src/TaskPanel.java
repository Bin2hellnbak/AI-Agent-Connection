package agent;

import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import com.mojang.blaze3d.platform.InputConstants;

final class TaskPanel {
    record Snapshot(String name,int total,int remaining,String phase,List<String> waiting,List<String> recent,long updated){}
    static volatile Snapshot state;
        static boolean pinned=false,auto=true;
    static void mode(String value){
        pinned=value.equals("always");
        auto=pinned||value.equals("true")||value.equals("auto");
    }
    static String mode(){return pinned?"always":auto?"auto":"off";}
    static void cycle(){mode(pinned?"off":auto?"always":"auto");}
    static void init(){
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("ai_agent_connection","task_list"),TaskPanel::draw);
    }
    static void draw(GuiGraphicsExtractor g){
        if(!auto)return;
        var mc=Minecraft.getInstance();var t=state;
        if(mc.gui.screen()!=null||mc.gameRenderer.mainCamera().isPanoramicMode())return;
        if(t==null){
            if(!pinned||mc.getSingleplayerServer()==null)return;
            t=new Snapshot("",0,0,"",List.of(),List.of(),0);
        }
        boolean planning=t.total<0;
        boolean busy=planning||t.remaining>0||!t.waiting.isEmpty();
        if(!pinned&&(!auto||!busy&&System.currentTimeMillis()-t.updated>4300))return;
        int width=Math.min(188,g.guiWidth()/2-12),x=7;
        int top=EditViews.enabled?Math.min(184,Math.max(76,g.guiWidth()/4))*9/16+27:8;
        int space=g.guiHeight()-(EditViews.enabled&&EditViews.limit==4?top:36)-top;
        int slots=Math.max(0,(space-45)/12);
        int count=Math.min(slots,t.waiting.size()+(pinned?Math.min(4,t.recent.size()):busy?0:Math.min(1,t.recent.size())));
        int h=42+count*12;
        if(space<42)top=g.guiHeight()/2-21;
        g.fill(x,top,x+width,top+h,0xe911171f);
        int accent=planning?0xff70d9ff:busy?0xffffc36b:0xff71e4b7;
        g.fill(x,top,x+2,top+h,accent);
        int l=x+7,y=top+5;
        g.text(mc.font,"AGENT TASKS",l,y,0xffe5ecf3,false);
        String q=t.waiting.isEmpty()?(pinned?"Pinned":""):"+"+t.waiting.size()+" more";
        g.text(mc.font,q,x+width-5-mc.font.width(q),y,0xffabb9cd,false);
        int pct=t.total==0?0:(t.total-t.remaining)*100/t.total;
        String suffix=busy&&!planning?pct+"%":"";
        g.text(mc.font,mc.font.plainSubstrByWidth(busy?t.name:"No active builds",width-39),l,y+13,accent,false);
        g.text(mc.font,suffix,x+width-5-mc.font.width(suffix),y+13,accent,false);
        if(busy){
            g.fill(l,y+24,x+width-6,y+26,0xff394252);
            if(planning){
                int offset=(int)((width-40)*(.5+.5*Math.sin(System.currentTimeMillis()/430.0)));
                g.fill(l+offset,y+24,l+offset+24,y+26,accent);
            }else g.fill(l,y+24,l+(width-13)*pct/100,y+26,accent);
        }
        String sub=planning?t.phase:busy?mc.font.plainSubstrByWidth(t.phase,width-86)+"  "+t.remaining+" left":"Queue empty";
        g.text(mc.font,mc.font.plainSubstrByWidth(sub,width-13),l,y+28,0xffabb9cd,false);
        for(int i=0;i<count;i++){
            String line=i<t.waiting.size()?(i+1)+". "+t.waiting.get(i):t.recent.get(i-t.waiting.size());
            g.text(mc.font,mc.font.plainSubstrByWidth(line,width-13),l,y+40+i*12,0xffdde4ed,false);
        }
    }
}




