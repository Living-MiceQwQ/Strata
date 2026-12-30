package com.strata.agent;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DelegationsTest {
    private final Delegations session = new Delegations();
    private final UUID owner = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final UUID operator = UUID.randomUUID();
    private final UUID fighter = UUID.randomUUID();
    private final UUID observer = UUID.randomUUID();

    @Test void onlyCurrentOwnerAndBodyGetTheLiveGrant() {
        session.grant(owner, operator);
        assertTrue(session.enabled(owner, operator));
        assertFalse(session.enabled(owner, null));
        assertFalse(session.enabled(null, operator));
        assertFalse(session.enabled(other, operator));
        assertFalse(session.enabled(owner, fighter));
        session.revoke(operator);
        assertFalse(session.enabled(owner, operator));
    }

    @Test void aCreatorCanDirectOnlyItsOwnFreshChildrenWithoutAnAdminGrant() {
        assertTrue(session.born(owner,operator,owner,fighter));
        assertTrue(session.born(owner,fighter,owner,observer));
        assertFalse(session.controls(owner,operator,owner,observer));
        assertFalse(session.born(owner,observer,owner,operator));
        assertFalse(session.born(owner,operator,other,UUID.randomUUID()));
        session.grant(owner,operator);
        session.revoke(operator);
        assertTrue(session.controls(owner,operator,owner,fighter));
        assertFalse(session.enabled(owner,fighter));
        session.clear();
        assertFalse(session.controls(owner,operator,owner,fighter));
    }

    @Test void ownershipAndGrantAreBothRequired() {
        assertFalse(session.link(owner, operator, owner, fighter));
        session.grant(owner, operator);
        assertFalse(session.enabled(other, operator));
        assertFalse(session.link(owner, operator, other, fighter));
        assertTrue(session.link(owner, operator, owner, fighter));
        assertTrue(session.controls(owner, operator, owner, fighter));
        assertFalse(session.controls(owner, operator, other, fighter));
        assertFalse(session.enabled(owner, fighter));
        assertFalse(session.controls(owner, operator, owner, UUID.randomUUID()));
    }

    @Test void explicitNestedGrantsCannotCreateCyclesOrStealChildren() {
        session.grant(owner, operator);
        session.grant(owner, fighter);
        session.grant(owner, observer);
        assertFalse(session.link(owner, operator, owner, operator));
        assertTrue(session.link(owner, operator, owner, fighter));
        assertTrue(session.link(owner, fighter, owner, observer));
        assertFalse(session.link(owner, observer, owner, operator));
        assertFalse(session.link(owner, operator, owner, observer));
        assertFalse(session.unlink(operator, observer));
        assertTrue(session.unlink(fighter, observer));
        assertTrue(session.link(owner, operator, owner, observer));
    }

    @Test void revocationAndServerStopForgetOldLinks() {
        session.grant(owner, operator);
        assertTrue(session.link(owner, operator, owner, fighter));
        session.revoke(operator);
        assertFalse(session.enabled(owner, operator));
        session.grant(owner, operator);
        assertFalse(session.controls(owner, operator, owner, fighter));
        assertTrue(session.link(owner, operator, owner, fighter));
        session.clear();
        assertNull(session.parent(fighter));
        assertFalse(session.enabled(owner, operator));
    }
}
