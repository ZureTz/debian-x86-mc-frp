package net.minecraft.core;

import java.util.Iterator;
import java.util.List;
import net.minecraft.tags.TagKey;

public interface HolderSet<T> extends Iterable<Holder<T>> {
    int size();
    boolean isBound();

    abstract class ListBacked<T> implements HolderSet<T> {
        protected abstract List<Holder<T>> contents();

        @Override
        public int size() {
            return contents().size();
        }

        @Override
        public Iterator<Holder<T>> iterator() {
            return contents().iterator();
        }
    }

    class Named<T> extends ListBacked<T> {
        private final TagKey<T> key;
        private List<Holder<T>> contents;

        public Named(TagKey<T> key, List<Holder<T>> initial) {
            this.key = key;
            this.contents = initial;
        }

        public TagKey<T> key() { return this.key; }

        @Override
        protected List<Holder<T>> contents() {
            return this.contents == null ? List.of() : this.contents;
        }

        @Override
        public boolean isBound() {
            return this.contents != null;
        }

        @Override
        public int size() {
            return super.size();
        }

        @Override
        public Iterator<Holder<T>> iterator() {
            return super.iterator();
        }

        void bind(List<Holder<T>> contents) {
            this.contents = List.copyOf(contents);
        }
    }
}
