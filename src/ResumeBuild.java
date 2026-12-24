package agent;
import net.minecraft.server.level.*;
import net.minecraft.core.BlockPos;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.fabricmc.loader.api.FabricLoader;
import java.nio.file.*;
import java.util.*;

final class ResumeBuild {
    private final Path file=FabricLoader.getInstance().getConfigDir().resolve("agent-resume.once");
    private boolean checked;
    private int ticks;
    private String name;
    private final Map<BlockPos,BlockState> probes=new LinkedHashMap<>();
    private ArrayDeque<Connection.Op> ops;
    private long job=-1;
    private BlockState parse(ServerLevel l,Map<String,BlockState> states,String b)throws Exception{
        if(!states.containsKey(b)){
            var state=BlockStateParser.parseForBlock(l.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK),b,false).blockState();
            Connection.check(!state.hasBlockEntity(),"No block entities in resume");
            states.put(b,state);
        }
        return states.get(b);
    }
    void tick(Connection c){
        if(checked||++ticks<100)return;
        var l=c.level;
        try{
            if(job>=0){
                if(c.viewId==job&&!c.pending.isEmpty())return;
                checked=true;
                if(c.viewId==job&&c.status.equals("complete")){
                    Files.move(file,file.resolveSibling("agent-resume-"+System.currentTimeMillis()+".done"));
                    System.out.println("Agent resumed build complete: "+c.changes.size()+" changed, "+c.skipped+" skipped");
                }
                return;
            }
            if(ops==null){
                checked=true;
                if(!Files.isRegularFile(file)||Files.size(file)>4000000||l!=l.getServer().overworld())return;
                try(var r=Files.newBufferedReader(file)){
                    var folder=l.getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
                    if(!folder.equals(r.readLine()))return;
                    name=r.readLine();
                    var cache=new HashMap<String,BlockState>();ops=new ArrayDeque<>();
                    for(String line;(line=r.readLine())!=null;){
                        var f=line.split(" ");
                        var b=new BlockPos(Integer.parseInt(f[0]),Integer.parseInt(f[1]),Integer.parseInt(f[2]));
                        Connection.check(l.isInWorldBounds(b)&&l.getWorldBorder().isWithinBounds(b),"Invalid position");
                        var before=parse(l,cache,f[3]);
                        if(f.length==4)probes.put(b,before);
                        else ops.add(new Connection.Op(b,parse(l,cache,f[4]),before));
                    }
                    Connection.check(probes.size()>=3&&probes.size()<=10&&ops.size()<=60000&&!ops.isEmpty(),"Bad resume");
                }
                checked=false;
            }
            if(!c.pending.isEmpty()||!c.jobs.isEmpty())return;
            boolean loaded=true;
            for(var e:probes.entrySet()){
                if(!c.prepare(e.getKey()))loaded=false;
                else if(l.getBlockState(e.getKey())!=e.getValue()){checked=true;return;}
            }
            if(!loaded)return;
            job=++c.nextId;
            c.startJob(new Connection.Job(job,name,ops,90,true,false,""));
            System.out.println("Agent resuming "+name+" with "+ops.size()+" expected-state edits");
        }catch(Exception e){checked=true;e.printStackTrace();}
    }
}
