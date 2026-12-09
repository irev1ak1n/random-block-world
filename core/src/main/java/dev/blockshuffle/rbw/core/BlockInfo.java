package dev.blockshuffle.rbw.core;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** One registered block; tags are stored without the leading {@code #}. */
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

    /** Accepts an id or a {@code #tag}. */
    public boolean matches(String selector) {
        return selector.startsWith("#") ? tags.contains(selector.substring(1)) : id.equals(selector);
    }
}
