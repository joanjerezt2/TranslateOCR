package org.apertium.grammar;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class ScopedStack<C> {
    private int depth = 0;
    private final List<C> pool = new ArrayList<>();
    private final Supplier<C> factory;
    private final Consumer<C> cleaner;

    public ScopedStack(Supplier<C> factory, Consumer<C> cleaner) {
        this.factory = factory;
        this.cleaner = cleaner;
    }

    public Proxy get() {
        return new Proxy();
    }

    public class Proxy implements AutoCloseable {
        private final C item;

        private Proxy() {
            int index = depth++;
            if (pool.size() <= index) {
                pool.add(factory.get());
            }
            this.item = pool.get(index);
        }

        // Equivalente a operator->() y operator*()
        public C value() {
            return item;
        }

        @Override
        public void close() {
            cleaner.accept(item);
            depth--;
        }
    }
}


