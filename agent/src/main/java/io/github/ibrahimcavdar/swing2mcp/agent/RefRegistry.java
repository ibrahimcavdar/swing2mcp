package io.github.ibrahimcavdar.swing2mcp.agent;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/**
 * Assigns stable, short ids ("e12") to components and other things on screen. Each keeps its ref for as
 * long as it is alive, so refs from an earlier snapshot stay valid.
 *
 * They are told apart by identity, not equals(): some applications have components that
 * delegate equals/hashCode to another component (e.g. a window facade for an internal frame).
 *
 * The registry holds them weakly: a handle that a toolkit makes up (for a row, say) has to be kept by the
 * toolkit for as long as the thing it stands for, or its ref dies with the next garbage collection.
 */
public final class RefRegistry {

    /** Weak key compared by identity. */
    private static final class Key extends WeakReference<Object> {
        final int hash;
        final String ref;

        Key(Object element, String ref, ReferenceQueue<Object> queue) {
            super(element, queue);
            this.hash = System.identityHashCode(element);
            this.ref = ref;
        }
    }

    private final Map<Integer, Key[]> byIdentity = new HashMap<Integer, Key[]>();
    private final Map<String, Key> byRef = new HashMap<String, Key>();
    private final ReferenceQueue<Object> collected = new ReferenceQueue<Object>();
    private int next = 1;

    public synchronized String refFor(Object element) {
        purge();
        int hash = System.identityHashCode(element);
        Key[] bucket = byIdentity.get(hash);
        if (bucket != null) {
            for (Key key : bucket) {
                if (key.get() == element) {
                    return key.ref;
                }
            }
        }
        Key key = new Key(element, "e" + next++, collected);
        Key[] grown = bucket == null ? new Key[1] : java.util.Arrays.copyOf(bucket, bucket.length + 1);
        grown[grown.length - 1] = key;
        byIdentity.put(hash, grown);
        byRef.put(key.ref, key);
        return key.ref;
    }

    public synchronized Object resolve(String ref) {
        Key key = byRef.get(ref);
        return key == null ? null : key.get();
    }

    /** For an element that now stands for something else: it gets a new ref, and the old one leads nowhere. */
    public synchronized void forget(Object element) {
        Key[] bucket = byIdentity.get(System.identityHashCode(element));
        for (int i = 0; bucket != null && i < bucket.length; i++) {
            if (bucket[i].get() == element) {
                bucket[i].clear();
                remove(bucket[i]);
                return;
            }
        }
    }

    private void purge() {
        for (Reference<?> gone; (gone = collected.poll()) != null; ) {
            remove((Key) gone);
        }
    }

    private void remove(Key key) {
        byRef.remove(key.ref);
        Key[] bucket = byIdentity.get(key.hash);
        if (bucket == null) {
            return;
        }
        int kept = 0;
        Key[] rest = new Key[bucket.length];
        for (Key k : bucket) {
            if (k != key) {
                rest[kept++] = k;
            }
        }
        if (kept == 0) {
            byIdentity.remove(key.hash);
        } else {
            byIdentity.put(key.hash, java.util.Arrays.copyOf(rest, kept));
        }
    }
}
