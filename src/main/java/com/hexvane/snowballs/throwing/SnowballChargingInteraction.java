package com.hexvane.snowballs.throwing;

import com.hexvane.snowballs.SnowballsPlugin;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.meta.MetaKey;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.ChargingInteraction;
import javax.annotation.Nonnull;

/** Native hold/release behavior with a private, short-lived aim preview while charging. */
public final class SnowballChargingInteraction extends ChargingInteraction {
    public static final BuilderCodec<SnowballChargingInteraction> CODEC = BuilderCodec
        .builder(SnowballChargingInteraction.class, SnowballChargingInteraction::new, ChargingInteraction.CODEC)
        .appendInherited(new KeyedCodec<>("Big", Codec.BOOLEAN), (o, v) -> o.big = v,
            o -> o.big, (o, p) -> o.big = p.big).add()
        .build();

    private static final float CHARGING_HELD = -1.0f;
    private static final long PREVIEW_INTERVAL_NANOS = 100_000_000L;
    // Interaction assets are shared: throttling belongs to this player's current interaction instance.
    private static final MetaKey<Long> LAST_PREVIEW_NANOS = Interaction.META_REGISTRY.registerMetaObject(i -> null);
    private boolean big;

    @Override protected void tick0(boolean firstRun, float time, @Nonnull InteractionType type,
                                   @Nonnull InteractionContext context, @Nonnull CooldownHandler cooldownHandler) {
        // Normally the interaction manager waits for this data before ticking a client-driven charge.
        if (context.getClientState() == null) {
            context.getState().state = InteractionState.NotFinished;
            return;
        }
        super.tick0(firstRun, time, type, context, cooldownHandler);
        // Native charging owns release, cancellation, and branch selection. It reports -1 only while held.
        if (context.getState().state != InteractionState.NotFinished
            || context.getClientState().chargeValue != CHARGING_HELD
            || context.getCommandBuffer() == null
            || context.getEntity() == null || !context.getEntity().isValid()) return;

        long now = System.nanoTime();
        Long previous = context.getInstanceStore().getIfPresentMetaObject(LAST_PREVIEW_NANOS);
        if (previous != null && now - previous < PREVIEW_INTERVAL_NANOS) return;
        context.getInstanceStore().putMetaObject(LAST_PREVIEW_NANOS, now);

        // These are the native release thresholds: 0, .15, ... 1.20 seconds => 0, .125, ... 1 charge.
        // Comparing the decoded float keys also avoids floating-point floor errors at exact thresholds.
        int tier = 0;
        if (sortedKeys != null) {
            for (int i = 0; i < sortedKeys.length && time >= sortedKeys[i]; i++) tier = i;
        }
        double charge = Math.min(1.0, tier / 8.0);
        SnowballsPlugin.get().combat().previewCharge(context, charge, big);
        // Preview particles expire on their own. Item changes can bypass tick0 entirely, so no final
        // callback or persistent particle/entity state is required to clean up a canceled preview.
    }
}
