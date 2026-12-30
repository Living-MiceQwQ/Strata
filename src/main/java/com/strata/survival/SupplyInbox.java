package com.strata.survival;

import com.dwinovo.numen.api.agent.inbox.EventQueue;

/** Refreshes a pending supply notice without waking a new model turn. */
public interface SupplyInbox {
    boolean strata$refreshNotice(String type, EventQueue.Entry latest);
}
