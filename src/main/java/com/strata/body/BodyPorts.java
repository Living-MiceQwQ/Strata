package com.strata.body;

import com.dwinovo.numen.api.entity.NumenPlayer;

/** Entry point for obtaining a port for a companion body. */
public final class BodyPorts {

    private BodyPorts() {}

    public static BodyPort of(NumenPlayer body) {
        return NumenBodyPort.of(body);
    }
}
