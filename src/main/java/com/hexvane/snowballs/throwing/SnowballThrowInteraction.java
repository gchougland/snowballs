package com.hexvane.snowballs.throwing;

import com.hexvane.snowballs.SnowballsPlugin;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import javax.annotation.Nonnull;

/** Throws a snowball at the charge the native charging interaction chose. Registered as {@code Snowballs_Throw}. */
public final class SnowballThrowInteraction extends SimpleInstantInteraction {
    public static final BuilderCodec<SnowballThrowInteraction> CODEC = BuilderCodec
        .builder(SnowballThrowInteraction.class, SnowballThrowInteraction::new, SimpleInstantInteraction.CODEC)
        .append(new KeyedCodec<>("Charge", Codec.DOUBLE), (o, v) -> o.charge = v, o -> o.charge).add()
        .append(new KeyedCodec<>("Big", Codec.BOOLEAN), (o, v) -> o.big = v, o -> o.big).add()
        .build();

    private double charge;
    private boolean big;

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
        context.getState().state = SnowballsPlugin.get().combat().launch(context, charge, big)
            ? InteractionState.Finished : InteractionState.Failed;
    }
}
