package com.hexvane.snowballs.throwing;

import com.hexvane.snowballs.SnowballsPlugin;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import javax.annotation.Nonnull;

/** Runs on the server when a thrown snowball hits something. Registered as {@code Snowballs_Impact}. */
public final class SnowballImpactInteraction extends SimpleInstantInteraction {
    public static final BuilderCodec<SnowballImpactInteraction> CODEC = BuilderCodec
        .builder(SnowballImpactInteraction.class, SnowballImpactInteraction::new, SimpleInstantInteraction.CODEC).build();

    @Nonnull
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    public boolean needsRemoteSync() {
        return false;
    }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                                       @Nonnull CooldownHandler cooldownHandler) {
        SnowballsPlugin.get().combat().impact(context);
        context.getState().state = InteractionState.Finished;
    }
}
