package me.skyadri.balancedtpa;

import me.skyadri.balancedtpa.command.TpaCommand;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;

@Mod(Balancedtpa.MODID)
public class Balancedtpa {

    public static final String MODID = "balancedtpa";

    public Balancedtpa() {
        // Register this class to the Forge EVENT_BUS
        MinecraftForge.EVENT_BUS.register(this);

        // Register the config so Config.onLoad() will be called
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    // This registers your /tpa commands
    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        TpaCommand.register(event.getDispatcher());
    }
}
