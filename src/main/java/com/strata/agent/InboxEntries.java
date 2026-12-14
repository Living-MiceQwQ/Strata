package com.strata.agent;

import com.dwinovo.numen.api.agent.inbox.EventQueue.Entry;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.AbstractList;
import java.util.ArrayList;

/**
 * Keep the ordered index hot. Above the protected budget, park immutable text in an
 * append-only scratch file. The normal Numen journal always gets complete entries
 * (including parked ones), so recovery never depends on this temporary file.
 */
public final class InboxEntries extends AbstractList<Entry> {
    private record Slot(Entry entry, long offset, int bytes) {}
    private final ArrayList<Slot> index = new ArrayList<>();
    private final int limit;
    private int resident;
    private FileChannel channel;
    private boolean blocked;

    public InboxEntries(int limit) { this.limit = limit; }
    public int resident() { return resident; }
    public boolean blocked() { return blocked; }
    @Override public int size() { return index.size(); }

    @Override public Entry get(int i) {
        Slot slot = index.get(i);
        if (slot.offset < 0) return slot.entry;
        ByteBuffer bytes = ByteBuffer.allocate(slot.bytes);
        try {
            while (bytes.hasRemaining()) {
                if (channel.read(bytes, slot.offset + bytes.position()) <= 0) throw new IOException("Short inbox read");
            }
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot read parked event " + slot.entry.id(), ex);
        }
        Entry e = slot.entry;
        return new Entry(e.type(), StandardCharsets.UTF_8.decode(bytes.flip()).toString(),
                e.ts(), e.urgent(), e.result(), e.id());
    }

    private Slot store(Entry e) {
        if (resident >= limit && !blocked && InboxGuard.protectedEvent(e)) {
            try {
                if (channel == null) channel = FileChannel.open(Files.createTempFile("strata-inbox-", ".bin"),
                        StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.DELETE_ON_CLOSE);
                long offset = channel.position();
                ByteBuffer bytes = StandardCharsets.UTF_8.encode(e.text());
                int length = bytes.remaining();
                while (bytes.hasRemaining()) channel.write(bytes);
                return new Slot(new Entry(e.type(), "", e.ts(), e.urgent(), e.result(), e.id()), offset, length);
            } catch (IOException ex) {
                blocked = true;
                LoggerFactory.getLogger("Strata").error("Cannot spill inbox. Retaining events and pausing new tools", ex);
            }
        }
        resident++;
        return new Slot(e, -1, 0);
    }

    @Override public void add(int i, Entry e) {
        index.add(i, store(e));
        modCount++;
    }

    @Override public Entry set(int i, Entry e) {
        Entry old = get(i);
        if (index.get(i).offset < 0) resident--;
        index.set(i, store(e));
        return old;
    }

    @Override public Entry remove(int i) {
        Entry old = get(i);
        if (index.remove(i).offset < 0) resident--;
        modCount++;
        if (size() < limit) blocked = false;
        if (size() == resident && channel != null) {
            try { channel.close(); }
            catch (IOException ex) { LoggerFactory.getLogger("Strata").warn("Closing inbox spill", ex); }
            channel = null;
        }
        return old;
    }
}
