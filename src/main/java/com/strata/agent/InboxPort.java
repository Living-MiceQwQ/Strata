package com.strata.agent;

import com.dwinovo.numen.api.agent.inbox.EventQueue.Entry;

import java.util.List;

public interface InboxPort {
    boolean strata$blocked();
    boolean strata$offer(Entry event);
    boolean strata$duplicate(String id);
    void strata$acknowledge();
    List<Entry> strata$unseen(List<Entry> batch, String lastUser);
}
