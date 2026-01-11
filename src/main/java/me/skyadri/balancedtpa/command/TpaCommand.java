package me.skyadri.balancedtpa.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import me.skyadri.balancedtpa.Config;

@Mod.EventBusSubscriber
public class TpaCommand {

    private static final Map<UUID, UUID> TPA_REQUESTS = new HashMap<>();
    private static final Map<UUID, ScheduledFuture<?>> TPA_EXPIRATIONS = new HashMap<>();
    private static final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4); // multiple tasks if needed

    private static class PendingTeleport {
        final ServerPlayer requester;
        final ServerPlayer target;
        final Item item;
        final int amount;

        double startX, startY, startZ;
        boolean movementCheckStarted = false;
        int lastSecondShown = 4; // for arrow sound countdown
        int honeyTickCounter = 0;
        int ticksRemaining = 60; // 3 seconds = 60 ticks
        ScheduledFuture<?> task; // scheduled repeating task

        PendingTeleport(ServerPlayer requester, ServerPlayer target, Item item, int amount) {
            this.requester = requester;
            this.target = target;
            this.item = item;
            this.amount = amount;
        }
    }

    private static final Map<UUID, PendingTeleport> ACTIVE_TELEPORTS = new HashMap<>();

    // ---------------- Commands ----------------
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {

        // --- /tpa ---
        dispatcher.register(
                Commands.literal("tpa")
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> {
                                    ServerPlayer requester = ctx.getSource().getPlayerOrException();
                                    ServerPlayer target = EntityArgument.getPlayer(ctx, "player");

                                    if (requester.getUUID().equals(target.getUUID())) {
                                        ctx.getSource().sendFailure(coloredRed("You cannot TPA to yourself."));
                                        return 0;
                                    }

                                    if (Config.enableDimensionGroups) {
                                        String requesterGroup = Config.getGroupForDimension(requester.level().dimension().location().toString());
                                        String targetGroup = Config.getGroupForDimension(target.level().dimension().location().toString());
                                        if (!requesterGroup.equals(targetGroup)) {
                                            ctx.getSource().sendFailure(coloredRed(Config.tpaDenyMessage));
                                            return 0;
                                        }
                                    }

                                    Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(Config.teleportItem));
                                    int amount = Config.teleportAmount;

                                    if (item == Items.AIR) {
                                        ctx.getSource().sendFailure(coloredRed("Config error: teleport item does not exist."));
                                        return 0;
                                    }

                                    if (requester.getInventory().countItem(item) < amount) {
                                        ctx.getSource().sendFailure(
                                                coloredRed("You need at least ")
                                                        .append(coloredLightPurple(Integer.toString(amount)))
                                                        .append(coloredRed(" "))
                                                        .append(coloredLightPurple(item.getDescription().getString()))
                                                        .append(coloredRed(" to send a TPA request."))
                                        );
                                        return 0;
                                    }

                                    // register TPA request
                                    TPA_REQUESTS.put(target.getUUID(), requester.getUUID());

                                    // schedule expiration in 2 minutes
                                    ScheduledFuture<?> expiration = scheduler.schedule(() -> requester.server.execute(() -> {
                                        UUID removed = TPA_REQUESTS.remove(target.getUUID());
                                        if (removed != null) {
                                            requester.sendSystemMessage(
                                                    coloredRed("Your TPA request to ").append(coloredLightPurple(target.getName().getString()))
                                                            .append(coloredRed(" has expired."))
                                            );
                                            target.sendSystemMessage(
                                                    coloredRed("TPA request from ").append(coloredLightPurple(requester.getName().getString()))
                                                            .append(coloredRed(" has expired."))
                                            );
                                        }
                                        TPA_EXPIRATIONS.remove(target.getUUID());
                                    }), 2, TimeUnit.MINUTES);

                                    TPA_EXPIRATIONS.put(target.getUUID(), expiration);

                                    requester.sendSystemMessage(
                                            coloredGold("TPA request sent to ").append(coloredLightPurple(target.getName().getString()))
                                    );
                                    MutableComponent accept = Component.literal("[/tpaccept]")
                                            .withStyle(style -> style.withColor(0x55FF55) // green
                                                    .withUnderlined(true)
                                                    .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                                            net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                                            "/tpaccept"
                                                    )));

                                    MutableComponent deny = Component.literal("[/tpdeny]")
                                            .withStyle(style -> style.withColor(0xFF5555) // red
                                                    .withUnderlined(true)
                                                    .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                                            net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                                            "/tpdeny"
                                                    )));

                                    target.sendSystemMessage(
                                            coloredGold("").append(coloredLightPurple(requester.getName().getString()))
                                                    .append(coloredGold(" wants to teleport to you. Use "))
                                                    .append(accept)
                                                    .append(coloredGold(" or "))
                                                    .append(deny)
                                                    .append(coloredGold("."))
                                    );


                                    return 1;
                                })
                        )
        );

        // --- /tpaccept ---
        dispatcher.register(
                Commands.literal("tpaccept")
                        .executes(ctx -> {
                            ServerPlayer target = ctx.getSource().getPlayerOrException();
                            UUID requesterId = TPA_REQUESTS.remove(target.getUUID());
                            ScheduledFuture<?> expiration = TPA_EXPIRATIONS.remove(target.getUUID());
                            if (expiration != null) expiration.cancel(false);

                            if (requesterId == null) {
                                ctx.getSource().sendFailure(coloredRed("You have no pending TPA requests."));
                                return 0;
                            }

                            ServerPlayer requester = target.server.getPlayerList().getPlayer(requesterId);
                            if (requester == null) {
                                ctx.getSource().sendFailure(coloredRed("The requesting player is no longer online."));
                                return 0;
                            }

                            Item item = BuiltInRegistries.ITEM.get(new ResourceLocation(Config.teleportItem));
                            int amount = Config.teleportAmount;

                            if (requester.getInventory().countItem(item) < amount) {
                                target.sendSystemMessage(
                                        coloredRed("").append(coloredLightPurple(requester.getName().getString()))
                                                .append(coloredRed(" does not have enough "))
                                                .append(coloredLightPurple(item.getDescription().getString()))
                                                .append(coloredRed(" to teleport."))
                                );
                                requester.sendSystemMessage(
                                        coloredRed("You need at least ")
                                                .append(coloredLightPurple(Integer.toString(amount)))
                                                .append(coloredRed(" "))
                                                .append(coloredLightPurple(item.getDescription().getString()))
                                                .append(coloredRed(" to teleport."))
                                );
                                return 0;
                            }

                            requester.sendSystemMessage(
                                    coloredGold("Teleport will occur in ").append(coloredLightPurple("3")).append(coloredGold(" seconds. Do not move!"))
                            );
                            target.sendSystemMessage(
                                    coloredGold("You accepted the teleport request from ").append(coloredLightPurple(requester.getName().getString())).append(coloredGold("."))
                            );

                            startTeleportCountdown(requester, target, item, amount);
                            return 1;
                        })
        );

        // --- /tpdeny ---
        dispatcher.register(
                Commands.literal("tpdeny")
                        .executes(ctx -> {
                            ServerPlayer target = ctx.getSource().getPlayerOrException();
                            UUID requesterId = TPA_REQUESTS.remove(target.getUUID());
                            ScheduledFuture<?> expiration = TPA_EXPIRATIONS.remove(target.getUUID());
                            if (expiration != null) expiration.cancel(false);

                            if (requesterId == null) {
                                ctx.getSource().sendFailure(coloredRed("You have no pending TPA requests."));
                                return 0;
                            }

                            ServerPlayer requester = target.server.getPlayerList().getPlayer(requesterId);
                            if (requester != null) {
                                requester.sendSystemMessage(coloredRed("Your teleport request was denied."));
                            }

                            target.sendSystemMessage(coloredRed("Teleport request denied."));
                            return 1;
                        })
        );
    }

    // ---------------- Teleport countdown ----------------
    private static void startTeleportCountdown(ServerPlayer requester, ServerPlayer target, Item item, int amount) {
        PendingTeleport pt = new PendingTeleport(requester, target, item, amount);
        pt.startX = requester.getX();
        pt.startY = requester.getY();
        pt.startZ = requester.getZ();

        ACTIVE_TELEPORTS.put(requester.getUUID(), pt);

        pt.task = scheduler.scheduleAtFixedRate(() -> requester.server.execute(() -> {
            if (!pt.requester.isAlive() || !pt.target.isAlive()) {
                ACTIVE_TELEPORTS.remove(requester.getUUID());
                pt.task.cancel(false);
                return;
            }

            pt.ticksRemaining--;

            // Start movement check after 1 second (last 2 seconds)
            if (!pt.movementCheckStarted && pt.ticksRemaining <= 40) {
                pt.movementCheckStarted = true;
                pt.startX = pt.requester.getX();
                pt.startY = pt.requester.getY();
                pt.startZ = pt.requester.getZ();
                pt.honeyTickCounter = 0;
            }

            // Arrow sound once per second
            int secondsLeft = (pt.ticksRemaining + 19) / 20;
            if (secondsLeft < pt.lastSecondShown && secondsLeft > 0) {
                pt.lastSecondShown = secondsLeft;
                pt.requester.displayClientMessage(
                        coloredGold("Teleporting in ").append(coloredLightPurple(Integer.toString(secondsLeft))).append(coloredGold(" seconds. Do not move!")),
                        true
                );
                pt.requester.level().playSound(
                        null, pt.requester.getX(), pt.requester.getY(), pt.requester.getZ(),
                        BuiltInRegistries.SOUND_EVENT.get(new ResourceLocation("minecraft:entity.arrow.hit_player")),
                        SoundSource.PLAYERS, 1.0f, 1.0f
                );
            }

            // Honey bottle sound every 5 ticks during last 2 seconds
            String registryName = BuiltInRegistries.ITEM.getKey(pt.item).toString();
            if (pt.movementCheckStarted &&
                    (registryName.equals("minecraft:potion") || registryName.equals("spelunkery:portal_fluid_bottle"))) {
                pt.honeyTickCounter++;
                if (pt.honeyTickCounter % 5 == 0) {
                    pt.requester.level().playSound(
                            null, pt.requester.getX(), pt.requester.getY(), pt.requester.getZ(),
                            BuiltInRegistries.SOUND_EVENT.get(new ResourceLocation("minecraft:item.honey_bottle.drink")),
                            SoundSource.PLAYERS, 1.0f, 1.0f
                    );
                }
            }

            // Movement check
            if (pt.movementCheckStarted) {
                double dx = Math.abs(pt.requester.getX() - pt.startX);
                double dy = Math.abs(pt.requester.getY() - pt.startY);
                double dz = Math.abs(pt.requester.getZ() - pt.startZ);
                if (dx > 0.1 || dy > 0.1 || dz > 0.1) {
                    pt.requester.sendSystemMessage(coloredRed("Teleport canceled because you moved!"));
                    pt.target.sendSystemMessage(
                            coloredRed("").append(coloredLightPurple(pt.requester.getName().getString())).append(coloredRed(" moved! Teleport canceled."))
                    );
                    ACTIVE_TELEPORTS.remove(pt.requester.getUUID());
                    pt.task.cancel(false);
                    return;
                }
            }

            // Item check
            if (pt.requester.getInventory().countItem(pt.item) < pt.amount) {
                pt.requester.sendSystemMessage(coloredRed("Teleport canceled: not enough items."));
                pt.target.sendSystemMessage(
                        coloredRed("").append(coloredLightPurple(pt.requester.getName().getString())).append(coloredRed(" no longer had enough items."))
                );
                ACTIVE_TELEPORTS.remove(pt.requester.getUUID());
                pt.task.cancel(false);
                return;
            }

            // Complete teleport
            if (pt.ticksRemaining <= 0) {
                int remaining = pt.amount;
                for (int i = 0; i < pt.requester.getInventory().items.size() && remaining > 0; i++) {
                    ItemStack stack = pt.requester.getInventory().items.get(i);
                    if (stack.is(pt.item)) {
                        int toRemove = Math.min(remaining, stack.getCount());
                        stack.shrink(toRemove);
                        if (stack.isEmpty()) pt.requester.getInventory().items.set(i, ItemStack.EMPTY);
                        remaining -= toRemove;
                    }
                }

                pt.requester.teleportTo(pt.target.serverLevel(), pt.target.getX(), pt.target.getY(), pt.target.getZ(),
                        pt.target.getYRot(), pt.target.getXRot());
                pt.requester.level().playSound(null, pt.requester.getX(), pt.requester.getY(), pt.requester.getZ(),
                        SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0f, 1.0f);

                if (registryName.equals("minecraft:potion") || registryName.equals("spelunkery:portal_fluid_bottle")) {
                    pt.requester.getInventory().placeItemBackInInventory(new ItemStack(Items.GLASS_BOTTLE, pt.amount));
                }

                pt.requester.sendSystemMessage(coloredGreen("Teleport completed!"));
                ACTIVE_TELEPORTS.remove(pt.requester.getUUID());
                pt.task.cancel(false);
            }
        }), 0, 50, TimeUnit.MILLISECONDS); // 50ms ≈ 1 tick
    }

    // ---------------- Color helpers ----------------
    private static MutableComponent coloredRed(String text) {
        return Component.literal(text).withStyle(style -> style.withColor(0xFF5555));
    }

    private static MutableComponent coloredGreen(String text) {
        return Component.literal(text).withStyle(style -> style.withColor(0x55FF55));
    }

    private static MutableComponent coloredGold(String text) {
        return Component.literal(text).withStyle(style -> style.withColor(0xFFAA00));
    }

    private static MutableComponent coloredLightPurple(String text) {
        return Component.literal(text).withStyle(style -> style.withColor(0xFF55FF));
    }
}
