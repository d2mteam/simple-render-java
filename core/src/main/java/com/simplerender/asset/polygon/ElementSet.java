package com.simplerender.asset.polygon;

import java.util.AbstractSet;
import java.util.BitSet;
import java.util.Collection;
import java.util.Iterator;

/**
 * Vertices, edges or faces by their numbers. Takes one bit for each, so it is small and quick to search even if a
 * hundred thousand are selected. ({@code Set.copyOf} is not: numbers in a row make it look through all of them.)
 * Immutable.
 */
final class ElementSet extends AbstractSet<Integer> {
    private final BitSet bits;

    ElementSet(Collection<Integer> numbers) {
        this(new BitSet());
        numbers.forEach(bits::set);
    }

    /** Takes over the bits: they must not be changed afterwards. */
    ElementSet(BitSet bits) {
        this.bits = bits;
    }

    @Override
    public boolean contains(Object number) {
        return number instanceof Integer n && n >= 0 && bits.get(n);
    }

    @Override
    public Iterator<Integer> iterator() {
        return bits.stream().iterator();
    }

    @Override
    public int size() {
        return bits.cardinality();
    }
}
