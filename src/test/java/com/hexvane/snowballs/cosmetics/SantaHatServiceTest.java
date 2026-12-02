package com.hexvane.snowballs.cosmetics;

import com.hypixel.hytale.protocol.PlayerSkin;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SantaHatServiceTest {
    @Test void rewardCopiesLiveSkinAndRestoresPreviousHatWithoutTouchingAccountAppearance() {
        PlayerSkin account = new PlayerSkin();
        account.headAccessory = "TopHat.Black";
        account.haircut = "Long.Walnut";
        account.cape = "Explorer.Blue";
        var overlay = new SantaHatService.Overlay();
        PlayerSkin rewarded = overlay.update(account, true);
        assertEquals("SantaHat.Red", rewarded.headAccessory);
        assertEquals("TopHat.Black", account.headAccessory);
        assertEquals(account.haircut, rewarded.haircut);
        assertEquals(account.cape, rewarded.cape);
        assertSame(rewarded, overlay.update(rewarded, true));
        PlayerSkin restored = overlay.update(rewarded, false);
        assertEquals(account, restored);
        assertNotSame(account, restored);
    }

    @Test void restorationPreservesOtherLiveCosmeticChangesAndNewHeadSelections() {
        PlayerSkin account = new PlayerSkin();
        var overlay = new SantaHatService.Overlay();
        PlayerSkin rewarded = overlay.update(account, true);
        rewarded.cape = "Explorer.Red";
        PlayerSkin restored = overlay.update(rewarded, false);
        assertNull(restored.headAccessory);
        assertEquals("Explorer.Red", restored.cape);

        PlayerSkin changedSkin = new PlayerSkin(account);
        changedSkin.headAccessory = "Beanie.Blue";
        PlayerSkin reapplied = overlay.update(changedSkin, true);
        assertEquals("Beanie.Blue", overlay.update(reapplied, false).headAccessory);
    }

    @Test void removalDoesNotClobberAnotherModsHeadOverrideOrAnAlreadyEquippedSantaHat() {
        var overlay = new SantaHatService.Overlay();
        PlayerSkin naturallySanta = new PlayerSkin();
        naturallySanta.headAccessory = "SantaHat.Red";
        assertSame(naturallySanta, overlay.update(naturallySanta, true));
        assertSame(naturallySanta, overlay.update(naturallySanta, false));

        PlayerSkin rewarded = overlay.update(new PlayerSkin(), true);
        PlayerSkin otherMod = new PlayerSkin(rewarded);
        otherMod.headAccessory = "OtherMod.Special";
        assertSame(otherMod, overlay.update(otherMod, false));
    }
}
