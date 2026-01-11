package me.skyadri.balancedtpa;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.*;
import java.util.stream.Collectors;

@Mod.EventBusSubscriber(modid = Balancedtpa.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class Config {

    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    // TPA item & amount
    public static final ForgeConfigSpec.ConfigValue<String> TELEPORT_ITEM = BUILDER
            .comment("Item required to use TPA. Can be vanilla or modded (modid:item_name).")
            .define("teleportItem", "minecraft:diamond");
    // Amount of teleport item consumed per teleport
    public static final ForgeConfigSpec.IntValue TELEPORT_AMOUNT = BUILDER
            .comment("Amount of teleport item consumed per teleport.")
            .defineInRange("teleportAmount", 1, 1, 64);
    // Enable / disable dimension group restriction
    public static final ForgeConfigSpec.BooleanValue ENABLE_DIMENSION_GROUPS = BUILDER
            .comment("If true, players can only TPA within the same dimension group. If false, dimension groups are ignored.")
            .define("enableDimensionGroups", false);
    // Dimension groups: map group_name -> list of dimension IDs
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> DIMENSION_GROUPS = BUILDER
            .comment("List of dimension groups. Format: groupName:dim1,dim2,... Example: overworld_group:minecraft:overworld,minecraft:the_nether")
            .defineList("dimensionGroups", Arrays.asList(
                    "overworld_group:minecraft:overworld,minecraft:the_nether,minecraft:the_end,ad_astra:earth_orbit",
                    "moon_group:ad_astra:moon,ad_astra:moon_orbit"
            ), Objects::nonNull);

    // TPA messages
    public static final ForgeConfigSpec.ConfigValue<String> TPA_DENY_MESSAGE = BUILDER
            .comment("Message shown when trying to teleport to a player in a different dimension group.")
            .define("tpaDenyMessage", "You cannot teleport to a player in a different dimension group!");


    public static final ForgeConfigSpec SPEC = BUILDER.build();

    // Runtime copies
    public static String teleportItem;
    public static int teleportAmount;
    public static boolean enableDimensionGroups;
    public static String tpaDenyMessage;

    // Runtime dimension group map: dimension ID -> group name
    public static final Map<String, String> dimensionToGroup = new HashMap<>();

    @SubscribeEvent
    static void onLoad(final ModConfigEvent event) {
        teleportItem = TELEPORT_ITEM.get();
        teleportAmount = TELEPORT_AMOUNT.get();
        tpaDenyMessage = TPA_DENY_MESSAGE.get();
        enableDimensionGroups = ENABLE_DIMENSION_GROUPS.get();

        dimensionToGroup.clear();
        for (Object raw : DIMENSION_GROUPS.get()) {
            String line = raw.toString();
            if (!line.contains(":")) continue;
            String[] split = line.split(":", 2);
            String groupName = split[0];
            String[] dims = split[1].split(",");
            for (String dim : dims) {
                dimensionToGroup.put(dim.trim(), groupName);
            }
        }
    }



    /**
     * Returns the group name for a given dimension ID.
     */
    public static String getGroupForDimension(String dimId) {
        return dimensionToGroup.getOrDefault(dimId, "");
    }
}
