package agent;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.core.*;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import java.util.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import java.net.*;
import java.nio.file.*;
import java.io.*;
import java.util.concurrent.*;

public class Connection implements ClientModInitializer {
    static final Gson G = new Gson();
    static final String key = UUID.randomUUID().toString();
    static final BlockingQueue<Request> queue = new ArrayBlockingQueue<>(8);
    record Request(JsonObject args, CompletableFuture<Object> reply, long deadline){}
    record Change(BlockPos pos, BlockState before, BlockState after){}
    record Op(BlockPos pos, BlockState state, BlockState expected){}
    final Deque<List<Change>> history = new ArrayDeque<>();
    ServerLevel level;
    String session;
    private final Map<ChunkPos,Long> active = new HashMap<>();
    private static final TicketType TEMP = new TicketType(200,TicketType.FLAG_LOADING | TicketType.FLAG_CAN_EXPIRE_IF_UNLOADED);
    boolean prepare(BlockPos p){
        var cp=ChunkPos.containing(p);
        long now=level.getGameTime();
        if(level.isLoaded(p)&&!active.containsKey(cp))return true;
        if(active.getOrDefault(cp,-1000L)<now-80){
            active.values().removeIf(t->t+200<now);
            check(active.containsKey(cp)||active.size()<64,"Too many distant chunks at once. Allow ten seconds to unload.");
            level.getChunkSource().addTicketWithRadius(TEMP,cp,1);
            active.put(cp,now);
        }
        return level.isLoaded(p);
    }
    long waitingSince=-1;
    ArrayDeque<Op> pending = new ArrayDeque<>();
    List<Change> changes = new ArrayList<>();
    int rate, skipped;
    record Job(long id,String title,ArrayDeque<Op> ops,int speed,boolean overwrite,boolean undo,String plan){}
    final Deque<Job> jobs=new ArrayDeque<>();
    final Deque<String> recent=new ArrayDeque<>();
    long nextId;
    record Plan(String title,String phase,long expires){}
    final LinkedHashMap<String,Plan> plans=new LinkedHashMap<>();
    String currentPlan="";
    void updatePlan(JsonObject a){
        String id=a.get("id").getAsString();
        check(id.matches("[a-zA-Z0-9_-]{1,80}"),"Invalid task id");
        String phase=a.get("phase").getAsString();
        var old=plans.get(id);
        if(phase.equals("Done")||phase.equals("Cancelled")){
            if(old!=null){
                plans.remove(id);
                recent.addFirst(phase+"  "+old.title);
                while(recent.size()>4)recent.removeLast();
            }
        }else{
            check(old!=null||plans.size()<8,"Too many plans");
            check(List.of("Surveying","Designing","Preparing","Checking","Refining","Waiting").contains(phase),"Invalid phase");
            String title=a.has("label")?a.get("label").getAsString().strip():old==null?"":old.title;
            check(!title.isBlank()&&title.length()<=60,"Provide a short build name");
            plans.put(id,new Plan(title,phase,System.currentTimeMillis()+600000L));
        }
        showTasks();
    }
    void showTasks(){
        var waiting=new ArrayList<String>();
        for(var j:jobs)waiting.add(j.title);
        Plan focus=null;
        for(var e:plans.entrySet()){
            if(!pending.isEmpty() && currentPlan.equals(e.getKey()))continue;
            Plan v=e.getValue();
            if(pending.isEmpty()&&focus==null)focus=v;
            else waiting.add(v.phase+" / "+v.title);
        }
        boolean planning=focus!=null;
        var parent=plans.get(currentPlan);
        String title=planning?focus.title:parent!=null?parent.title:viewName;
        String phase=planning?focus.phase:waitingSince>=0?"Loading terrain":undoing?"Undoing":parent!=null?viewName:"Building";
        TaskPanel.state=new TaskPanel.Snapshot(title,planning?-1:total,pending.size(),phase,waiting,List.copyOf(recent),System.currentTimeMillis());
    }
    void startJob(Job job){
        currentPlan=job.plan;viewId=job.id;viewName=job.title;pending=job.ops;total=pending.size();rate=job.speed;
        undoing=job.undo;replace=job.overwrite;skipped=0;changes=new ArrayList<>();
        status=undoing?"undoing":"building";showTasks();
    }
    long viewId; int total;
    String viewName;
    boolean undoing, replace;
    String status = "idle";

    public void onInitializeClient(){
        EditViews.init();TaskPanel.init();
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> reset(null));
        Thread.startVirtualThread(() -> {
            try(var socket = new ServerSocket(0,8,InetAddress.getByName("127.0.0.1"))){
                Path file=FabricLoader.getInstance().getGameDir().resolve(".agent-connection.json");
                Files.writeString(file,G.toJson(Map.of("key",key,"port",socket.getLocalPort())));
                while(true){
                    Socket peer=socket.accept();
                    Thread.startVirtualThread(() -> serve(peer));
                }
            }catch(Exception e){e.printStackTrace();}
        });
    }
    static void serve(Socket peer){
        try(peer){
            peer.setSoTimeout(4000);
            var in=new DataInputStream(peer.getInputStream());
            int size=in.readInt();
            if(size<1 || size>1000000)return;
            var a=JsonParser.parseString(new String(in.readNBytes(size),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            if(!key.equals(a.get("key").getAsString()))return;
            var f=new CompletableFuture<Object>();
            Object result;
            if(!queue.offer(new Request(a,f,System.nanoTime()+3_000_000_000L)))result=Map.of("error","Queue full");
            else try{result=f.get(10,TimeUnit.SECONDS);}
            catch(Exception e){result=Map.of("error","Enter an unpaused singleplayer world. Camera capture requires active rendering.");}
            peer.getOutputStream().write(G.toJson(result).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }catch(Exception ignored){}
    }
    ResumeBuild resume=new ResumeBuild();
    void reset(ServerLevel l){
        resume=new ResumeBuild();
        FarView.reset();plans.clear();currentPlan="";jobs.clear();recent.clear();TaskPanel.state=null;EditViews.reset();active.clear();waitingSince=-1;level=l; session=UUID.randomUUID().toString(); history.clear();
        pending.clear(); changes=new ArrayList<>(); status="idle"; skipped=0;
    }
    void tick(MinecraftServer s){
        var players=s.getPlayerList().getPlayers();
        if(!s.isSingleplayer() || s.isPublished() || players.size()!=1){
            if(level!=null)reset(null);
            var q=queue.poll(); if(q!=null)q.reply.complete(Map.of("error","Private singleplayer only"));
            return;
        }
        var p=players.getFirst();
        if(level!=p.level())reset(p.level());
        if(s.isPaused())return;
        FarView.tick(level);
        resume.tick(this);
        if(!plans.isEmpty()&&plans.values().removeIf(plan->plan.expires<System.currentTimeMillis()))showTasks();
        var q=queue.poll();
        if(q!=null){
            try{
                check(System.nanoTime()<q.deadline,"Request expired");
                Object answer=handle(q,p);
                if(answer!=null)q.reply.complete(answer);
            }catch(Exception e){q.reply.complete(Map.of("error",e.toString()));}
        }
        if(!pending.isEmpty())try{
            long start=System.nanoTime();
            for(int i=0;i<rate && !pending.isEmpty() && System.nanoTime()-start<2500000;i++){
                Op op=pending.element();
                BlockPos b=op.pos;
                if(!prepare(b)){
                    if(waitingSince<0)waitingSince=level.getGameTime();
                    check(level.getGameTime()-waitingSince<600,"Chunk load timed out");
                    break;
                }
                waitingSince=-1; pending.remove();
                var old=level.getBlockState(b);
                if(old==op.state)continue;
                if((op.expected!=null&&old!=op.expected) || old.hasBlockEntity() || (undoing?old!=op.expected:!replace&&!old.canBeReplaced())
                  || (!op.state.isAir() && p.getBoundingBox().intersects(new AABB(b)))){
                    skipped++;continue;
                }
                if(level.setBlock(b,op.state,2))changes.add(new Change(b,old,op.state));
                else skipped++;
            }
            if(!changes.isEmpty())EditViews.publish(viewId,viewName,changes.getLast().pos,total,pending.size());
            if(pending.isEmpty())finish("complete");else showTasks();
        }catch(Exception e){finish("stopped: "+e);}
    }
    void finish(String reason){
        if(!changes.isEmpty())EditViews.publish(viewId,viewName,changes.getLast().pos,total,0);
        if(!undoing && !changes.isEmpty()){
            history.push(changes); if(history.size()>10)history.removeLast();
        }
        if(!plans.containsKey(currentPlan))recent.addFirst((reason.equals("complete")?(skipped>0?"Skipped "+skipped:"Done"):reason.equals("cancelled")?"Cancelled":"Stopped")+"  "+viewName);
        while(recent.size()>4)recent.removeLast();
        var plan=plans.get(currentPlan);
        if(plan!=null)plans.put(currentPlan,new Plan(plan.title,"Checking",System.currentTimeMillis()+600000L));
        currentPlan="";
        waitingSince=-1; pending.clear(); status=reason;
        if(!reason.equals("complete"))jobs.clear();
        if(!jobs.isEmpty())startJob(jobs.removeFirst());else showTasks();
    }
    static void check(boolean valid,String msg){if(!valid)throw new IllegalArgumentException(msg);}
    // Edits may place only registered vanilla blocks. Undo restores the original state.
    static BlockState placement(ServerLevel world,String input)throws Exception{
        var blocks=world.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK);
        var state=BlockStateParser.parseForBlock(blocks,input,false).blockState();
        check("minecraft".equals(blocks.getKey(state.getBlock()).getNamespace()),"Only minecraft: blocks can be placed");
        return state;
    }
    static int number(JsonObject a,String k,int fallback){return a.has(k)?a.get(k).getAsBigDecimal().intValueExact():fallback;}
    static BlockPos pos(JsonElement e){
        var a=e.getAsJsonArray(); check(a.size()==3,"Expected [x,y,z]");
        return new BlockPos(a.get(0).getAsBigDecimal().intValueExact(),a.get(1).getAsBigDecimal().intValueExact(),a.get(2).getAsBigDecimal().intValueExact());
    }
    static int[] xyz(BlockPos b){return new int[]{b.getX(),b.getY(),b.getZ()};}
    Map<String,Object> report(){
        return Map.of("plans",plans,"status",status,"task",viewName==null?"":viewName,"queued",jobs.stream().map(Job::title).toList(),"remaining",pending.size()+jobs.stream().mapToInt(j->j.ops.size()).sum(),"changed",changes.size(),"skipped",skipped,"undoDepth",history.size());
    }
    Object handle(Request req,ServerPlayer p)throws Exception{
        var a=req.args;
        String action=a.get("action").getAsString();
        if(action.equals("task")){
            if(a.has("session"))check(session.equals(a.get("session").getAsString()),"World changed. Call where first.");
            updatePlan(a);
        }
        if(action.equals("where")||action.equals("task")){
            var out=new HashMap<String,Object>(report());
            out.put("session",session); out.put("dimension",level.dimension().toString());
            out.put("feet",xyz(p.blockPosition())); out.put("yaw",p.getYRot());out.put("pitch",p.getXRot());
            if(p.pick(64,1,false) instanceof BlockHitResult hit && hit.getType()==HitResult.Type.BLOCK){
                out.put("target",xyz(hit.getBlockPos()));out.put("face",hit.getDirection().toString());
            }
            return out;
        }
        check(session.equals(a.get("session").getAsString()),"World changed. Call where first.");
        if(action.equals("camera")){
            Photo.capture(level,a,req.reply); return null;
        }
        if(action.equals("cancel")){
            plans.clear();if(!pending.isEmpty())finish("cancelled");else showTasks();
            return report();
        }
        boolean scan=action.equals("scan");
        check(scan||pending.isEmpty()||action.equals("build")&&jobs.size()<5,"Build queue full or undo requested during build");
        int speed=number(a,"rate",32);
        check(speed>=1&&speed<=1024,"rate must be 1..1024");
        var ops=new ArrayDeque<Op>();
        if(action.equals("undo")){
            check(!history.isEmpty(),"Nothing to undo");
            for(Change c:history.pop())ops.addFirst(new Op(c.pos,c.before,c.after));
        }else{
            check(scan||action.equals("build"),"Unknown action");
            var boxes=new JsonArray();
            if(scan)boxes.add(a);else boxes=a.getAsJsonArray("boxes");
            check(boxes.size()>0&&boxes.size()<=4096,"Expected 1..4096 boxes");
            for(var element:boxes){
                var box=element.getAsJsonObject();
                BlockPos lo=pos(box.get("from")),hi=box.has("to")?pos(box.get("to")):lo;
                for(var b:List.of(lo,hi))check(level.isInWorldBounds(b)&&level.getWorldBorder().isWithinBounds(b),"Outside world bounds");
                long volume=1;
                for(int n:new int[]{lo.getX()-hi.getX(),lo.getY()-hi.getY(),lo.getZ()-hi.getZ()}){
                    volume*=1L+Math.abs(n);
                    check(volume+ops.size()<=(scan?4096:32768),"Volume limit");
                }
                BlockState state=null;
                if(!scan){
                    state=placement(level,box.get("block").getAsString());
                    check(!state.hasBlockEntity()||state.is(Blocks.CAMPFIRE)||state.is(Blocks.SOUL_CAMPFIRE),"Block entities excluded");
                }
                var palette=new ArrayList<String>(); var ids=new HashMap<BlockState,Integer>();var data=new ArrayList<Integer>();
                for(var b:BlockPos.betweenClosed(lo,hi)){
                    if(scan&&!prepare(b)){
                        check(queue.offer(req),"Queue full");
                        return null;
                    }
                    if(scan)data.add(ids.computeIfAbsent(level.getBlockState(b),st->{palette.add(BlockStateParser.serialize(st));return palette.size()-1;}));
                    else ops.add(new Op(b.immutable(),state,null));
                }
                if(scan)return Map.of("palette",palette,"indices",data,"order","x fastest, then y, then z, from minimum corner");
            }
        }
        boolean reverse=action.equals("undo");
        long id=++nextId;
        String name=reverse?"Undo":a.has("label")&&a.get("label").isJsonPrimitive()?a.get("label").getAsString().strip():"Build "+id;
        if(name.isBlank())name="Build "+id;
        if(name.length()>60)name=name.substring(0,60);
        Job job=new Job(id,name,ops,speed,!reverse&&a.has("replace")&&a.get("replace").getAsBoolean(),reverse,a.has("id")?a.get("id").getAsString():"");
        if(pending.isEmpty())startJob(job);else{jobs.addLast(job);showTasks();}
        return report();
    }
}

