package dev.blockshuffle.rbw.core;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Immutable description of one registered block.
 *
 * @param id     registry identifier such as {@code minecraft:stone}
 * @param traits behavioural properties
 * @param tags   block tags without the leading {@code #}
 */
public record BlockInfo(String id, Set<Trait> traits, Set<String> tags) {
    public BlockInfo {
        EnumSet<Trait> copy = EnumSet.noneOf(Trait.class);
        copy.addAll(traits);
        traits = Collections.unmodifiableSet(copy);
        tags = Set.copyOf(tags);
    }

    public boolean has(Trait trait) {
        return traits.contains(trait);
    }

    /** True if {@code selector} (an id or a {@code #tag}) matches this block. */
    public boolean matches(String selector) {
        return selector.startsWith("#") ? tags.contains(selector.substring(1)) : id.equals(selector);
    }
}
