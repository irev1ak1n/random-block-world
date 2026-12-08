package dev.blockshuffle.rbw.core.config;

/** Text written on first start. */
public final class DefaultConfig {
    public static final String TEXT = """
            // Random Block World. See CONFIGURATION.md. Changes apply to newly generated chunks only.
            {
              "schemaVersion": 1,
              "enabled": true,
              "debugLogging": false,
              "commandPermissionLevel": 2,

              // per_block, weighted, block_type or per_chunk
              "mode": "per_block",
              // percentage of eligible blocks that are replaced, 0 to 100
              "intensity": 100,
              // extra seed mixed with the world seed
              "seed": "",
              // progression_safe, balanced_chaos, extreme_chaos or custom
              "preset": "balanced_chaos",

              // block ids or #tags
              "whitelist": [],
              "blacklist": [],
              "protectedBlocks": [],
              "unprotectedBlocks": [],
              "protectedStructures": [],
              "unprotectedStructures": [],
              "weights": {},

              "customDimensions": false,
              "dimensions": {
                "minecraft:overworld": { "enabled": true },
                "minecraft:the_nether": { "enabled": true },
                "minecraft:the_end": { "enabled": true }
              }
            }
            """;

    private DefaultConfig() {
    }
}
