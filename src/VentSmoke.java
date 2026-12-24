package agent;
import java.util.Random;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;

public class VentSmoke implements ClientModInitializer {
    private static final BlockPos[] vents = {
        new BlockPos(149,63,264), new BlockPos(145,63,274),
        new BlockPos(174,63,295), new BlockPos(181,63,297)
    };
    private final Random rng=new Random();
    public void onInitializeClient(){
        ClientTickEvents.END_CLIENT_TICK.register(mc->{
            var world=mc.level;
            var server=mc.getSingleplayerServer();
            if(world==null || mc.player==null || world.dimension()!=Level.OVERWORLD ||
               server==null || server.isPublished() || mc.isPaused())return;
            long tick=world.getGameTime();
            for(int i=0;i<vents.length;i++){
                BlockPos p=vents[i];
                if((tick+i)%2!=0 || !p.closerThan(mc.player.blockPosition(),155) || !world.isLoaded(p))continue;
                var state=world.getBlockState(p);
                boolean vent=state.is(Blocks.FIRE) && world.getBlockState(p.below()).is(Blocks.NETHERRACK)
                  && world.getBlockState(p.east()).is(Blocks.BASALT) && world.getBlockState(p.west()).is(Blocks.BASALT);
                if(!vent && !CampfireBlock.isLitCampfire(state))continue;
                double phase=tick*.032+i*1.8;
                double wind=-.024+.012*Math.sin(tick*.009);
                double speed=.102+.025*rng.nextDouble()+.009*Math.sin(phase);
                var smoke=mc.particleEngine.createParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                    p.getX()+.5+rng.nextGaussian()*.14,p.getY()+.95,p.getZ()+.5+rng.nextGaussian()*.14,0,0,0);
                if(smoke instanceof SingleQuadParticle puff){
                    puff.setParticleSpeed(wind+.009*Math.sin(phase)+.006*rng.nextGaussian(),speed,
                         .009*Math.cos(phase)+.006*rng.nextGaussian());
                    puff.setLifetime(205+rng.nextInt(90));
                    puff.scale(1.55f+rng.nextFloat()*.95f);
                    float shade=.34f+.25f*rng.nextFloat();
                    puff.setColor(shade,shade*.95f,shade*.92f);
                }
            }
        });
    }
}
