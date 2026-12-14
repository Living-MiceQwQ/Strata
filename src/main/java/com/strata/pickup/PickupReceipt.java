package com.strata.pickup;

import com.dwinovo.numen.api.entity.NumenPlayer;

/** A receipt for the bot taking the whole stack from this item entity. */
public interface PickupReceipt {
    boolean strata$pickedUpBy(NumenPlayer body);
    boolean strata$availableTo(NumenPlayer body);
    PickupOrigin strata$origin();
    PickupSources.Batch strata$batch();
    void strata$mark(PickupOrigin origin, PickupSources.Batch batch);
}
