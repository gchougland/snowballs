package com.hexvane.snowballs.world;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3i;

/** Registered as Snowballs_Pile_Use. */
public final class SnowballPileUseInteraction extends SimpleBlockInteraction {
    public static final BuilderCodec<SnowballPileUseInteraction> CODEC = BuilderCodec
        .builder(SnowballPileUseInteraction.class, SnowballPileUseInteraction::new, SimpleBlockInteraction.CODEC).build();

    @Override protected void interactWithBlock(World world, CommandBuffer<EntityStore> commandBuffer,
        InteractionType type, InteractionContext context, ItemStack itemInHand, Vector3i targetBlock,
        CooldownHandler cooldownHandler) {
        SnowballWorldService service = SnowballWorldService.get();
        if (service == null || type != InteractionType.Use) {
            context.getState().state = InteractionState.Failed;
            return;
        }
        var ref = context.getEntity();
        var store = commandBuffer.getStore();
        Vector3i position = new Vector3i(targetBlock);
        world.execute(() -> service.pickPile(store, ref, position, System.currentTimeMillis()));
        context.getState().state = InteractionState.Finished;
    }

    @Override protected void simulateInteractWithBlock(InteractionType type, InteractionContext context,
        ItemStack itemInHand, World world, Vector3i targetBlock) {}
}
