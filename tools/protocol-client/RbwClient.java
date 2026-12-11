import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.cloudburstmc.math.vector.Vector3i;
import org.geysermc.mcprotocollib.network.ClientSession;
import org.geysermc.mcprotocollib.network.Session;
import org.geysermc.mcprotocollib.network.event.session.DisconnectedEvent;
import org.geysermc.mcprotocollib.network.event.session.SessionAdapter;
import org.geysermc.mcprotocollib.network.factory.ClientNetworkSessionFactory;
import org.geysermc.mcprotocollib.network.packet.Packet;
import org.geysermc.mcprotocollib.protocol.MinecraftProtocol;
import org.geysermc.mcprotocollib.protocol.codec.MinecraftTypes;
import org.geysermc.mcprotocollib.protocol.data.game.chunk.ChunkSection;
import org.geysermc.mcprotocollib.protocol.data.game.entity.object.Direction;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.Hand;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.PlayerAction;
import org.geysermc.mcprotocollib.protocol.data.game.item.ItemStack;
import org.geysermc.mcprotocollib.protocol.data.game.level.block.BlockChangeEntry;
import org.geysermc.mcprotocollib.protocol.packet.common.clientbound.ClientboundDisconnectPacket;
import org.geysermc.mcprotocollib.protocol.packet.common.clientbound.ClientboundPingPacket;
import org.geysermc.mcprotocollib.protocol.packet.common.serverbound.ServerboundPongPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundCommandsPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundLoginPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundRespawnPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundSystemChatPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.player.ClientboundPlayerPositionPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.player.ClientboundSetHealthPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetContentPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetSlotPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundBlockUpdatePacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundChunkBatchFinishedPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundForgetLevelChunkPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundLevelChunkWithLightPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundSectionBlocksUpdatePacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundChatCommandPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundChatPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundPlayerLoadedPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.level.ServerboundAcceptTeleportationPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.level.ServerboundChunkBatchReceivedPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundMovePlayerPosPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundPlayerActionPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundSetCarriedItemPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundUseItemOnPacket;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

// Speaks the vanilla protocol through MCProtocolLib, driven by JSON lines on stdin like tools/bot/client.js
public class RbwClient {
    static final Gson GSON = new Gson();
    static final Object OUT = new Object();

    static String[] stateNames;
    static String[] itemNames;
    static int blockStates, biomes;

    static volatile ClientSession session;
    static volatile double x, y, z;
    static volatile String dimension = "";
    static volatile float health = 20;
    static volatile String gameMode = "";
    static volatile boolean spawned;
    static final List<String> commands = new ArrayList<>();
    static final AtomicInteger chunksReceived = new AtomicInteger();
    static final AtomicInteger sequence = new AtomicInteger();
    static final Map<Long, ChunkSection[]> chunks = new ConcurrentHashMap<>();
    static final ItemStack[] inventory = new ItemStack[46];

    static void send(Map<String, Object> message) {
        synchronized (OUT) {
            System.out.println(GSON.toJson(message));
            System.out.flush();
        }
    }

    static Map<String, Object> event(String name, Object... pairs) {
        Map<String, Object> map = new HashMap<>();
        map.put("event", name);
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xffffffffL);
    }

    static int minY() {
        return dimension.endsWith("overworld") ? -64 : 0;
    }

    static String stateAt(int bx, int by, int bz) {
        ChunkSection[] sections = chunks.get(key(Math.floorDiv(bx, 16), Math.floorDiv(bz, 16)));
        if (sections == null) return null;
        int index = Math.floorDiv(by - minY(), 16);
        if (index < 0 || index >= sections.length || sections[index] == null) return null;
        int id = sections[index].getBlock(Math.floorMod(bx, 16), Math.floorMod(by - minY(), 16), Math.floorMod(bz, 16));
        return id >= 0 && id < stateNames.length ? stateNames[id] : "unknown:" + id;
    }

    static void setState(int bx, int by, int bz, int id) {
        ChunkSection[] sections = chunks.get(key(Math.floorDiv(bx, 16), Math.floorDiv(bz, 16)));
        if (sections == null) return;
        int index = Math.floorDiv(by - minY(), 16);
        if (index < 0 || index >= sections.length || sections[index] == null) return;
        sections[index].setBlock(Math.floorMod(bx, 16), Math.floorMod(by - minY(), 16), Math.floorMod(bz, 16), id);
    }

    static String text(Component component) {
        return GsonComponentSerializer.gson().serialize(component);
    }

    static void handle(Session s, Packet packet) {
        if (packet instanceof ClientboundPingPacket ping) {
            s.send(new ServerboundPongPacket(ping.getId()));
        } else if (packet instanceof ClientboundLoginPacket login) {
            dimension = login.getCommonPlayerSpawnInfo().getWorldName().asString();
            gameMode = String.valueOf(login.getCommonPlayerSpawnInfo().getGameMode());
        } else if (packet instanceof ClientboundRespawnPacket respawn) {
            dimension = respawn.getCommonPlayerSpawnInfo().getWorldName().asString();
            chunks.clear();
        } else if (packet instanceof ClientboundPlayerPositionPacket position) {
            x = position.getPosition().getX();
            y = position.getPosition().getY();
            z = position.getPosition().getZ();
            if (System.getenv("RBW_TRACE") != null) send(event("teleport", "x", x, "y", y, "z", z, "rel", String.valueOf(position.getRelatives()), "tid", position.getId(), "yaw", position.getYRot(), "pitch", position.getXRot()));
            s.send(new ServerboundAcceptTeleportationPacket(position.getId(), x, y, z, position.getYRot(), position.getXRot()));
            if (!spawned) {
                spawned = true;
                s.send(ServerboundPlayerLoadedPacket.INSTANCE);
                send(event("spawn"));
            }
        } else if (packet instanceof ClientboundLevelChunkWithLightPacket chunk) {
            ByteBuf buffer = Unpooled.wrappedBuffer(chunk.getChunkData());
            List<ChunkSection> sections = new ArrayList<>();
            while (buffer.isReadable()) sections.add(MinecraftTypes.readChunkSection(buffer, blockStates, biomes));
            chunks.put(key(chunk.getX(), chunk.getZ()), sections.toArray(new ChunkSection[0]));
            chunksReceived.incrementAndGet();
        } else if (packet instanceof ClientboundForgetLevelChunkPacket forget) {
            chunks.remove(key(forget.getX(), forget.getZ()));
        } else if (packet instanceof ClientboundChunkBatchFinishedPacket) {
            s.send(new ServerboundChunkBatchReceivedPacket(25f));
        } else if (packet instanceof ClientboundBlockUpdatePacket update) {
            Vector3i p = update.getEntry().getPosition();
            setState(p.getX(), p.getY(), p.getZ(), update.getEntry().getBlock());
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket update) {
            for (BlockChangeEntry entry : update.getEntries()) {
                Vector3i p = entry.getPosition();
                setState(p.getX(), p.getY(), p.getZ(), entry.getBlock());
            }
        } else if (packet instanceof ClientboundSetHealthPacket h) {
            health = h.getHealth();
        } else if (packet instanceof ClientboundContainerSetContentPacket content && content.getContainerId() == 0) {
            for (int i = 0; i < inventory.length && i < content.getItems().length; i++) inventory[i] = content.getItems()[i];
        } else if (packet instanceof ClientboundContainerSetSlotPacket slot && slot.getContainerId() == 0
                && slot.getSlot() >= 0 && slot.getSlot() < inventory.length) {
            inventory[slot.getSlot()] = slot.getItem();
        } else if (packet instanceof ClientboundCommandsPacket tree) {
            commands.clear();
            var nodes = tree.getNodes();
            for (int child : nodes[tree.getFirstNodeIndex()].getChildIndices()) commands.add(nodes[child].getName());
        } else if (packet instanceof ClientboundSystemChatPacket chat) {
            send(event("message", "text", text(chat.getContent())));
        } else if (packet instanceof ClientboundDisconnectPacket disconnect) {
            send(event("kicked", "reason", text(disconnect.getReason())));
        }
    }

    static String itemName(ItemStack stack) {
        return stack == null || stack.getAmount() <= 0 ? null : itemNames[stack.getId()];
    }

    static Object operate(String op, Map<String, Object> m) throws Exception {
        switch (op) {
            case "state": {
                List<String> items = new ArrayList<>();
                for (ItemStack stack : inventory) if (itemName(stack) != null) items.add(itemName(stack));
                Map<String, Object> result = new HashMap<>();
                result.put("position", new double[]{x, y, z});
                result.put("dimension", dimension);
                result.put("health", health);
                result.put("gameMode", gameMode);
                result.put("commands", new ArrayList<>(commands));
                result.put("chunksReceived", chunksReceived.get());
                result.put("items", items);
                return result;
            }
            case "block": {
                int[] p = position(m);
                String state = stateAt(p[0], p[1], p[2]);
                if (state == null) return null;
                Map<String, Object> result = new HashMap<>();
                Map<String, String> properties = new HashMap<>();
                String[] parts = state.split("\\|", 2);
                if (parts.length == 2 && !parts[1].isEmpty()) for (String pair : parts[1].split(",")) properties.put(pair.split("=")[0], pair.split("=")[1]);
                result.put("name", parts[0].replace("minecraft:", ""));
                result.put("properties", properties);
                return result;
            }
            case "blocks": {
                List<String> names = new ArrayList<>();
                for (Object entry : (List<?>) m.get("positions")) {
                    List<?> p = (List<?>) entry;
                    String state = stateAt(((Number) p.get(0)).intValue(), ((Number) p.get(1)).intValue(), ((Number) p.get(2)).intValue());
                    names.add(state == null ? null : state.split("\\|")[0].replace("minecraft:", ""));
                }
                return names;
            }
            case "dig": {
                int[] p = position(m);
                Vector3i at = Vector3i.from(p[0], p[1], p[2]);
                session.send(new ServerboundPlayerActionPacket(PlayerAction.START_DIGGING, at, Direction.UP, sequence.incrementAndGet()));
                Thread.sleep(1500);
                session.send(new ServerboundPlayerActionPacket(PlayerAction.FINISH_DIGGING, at, Direction.UP, sequence.incrementAndGet()));
                return true;
            }
            case "equip": {
                String wanted = (String) m.get("item");
                for (int slot = 36; slot <= 44; slot++) {
                    if (wanted.equals(itemName(inventory[slot]))) {
                        session.send(new ServerboundSetCarriedItemPacket(slot - 36));
                        return true;
                    }
                }
                throw new Exception("no " + wanted);
            }
            case "place":
            case "activate": {
                int[] p = position(m);
                Direction face = Direction.UP;
                session.send(new ServerboundUseItemOnPacket(Vector3i.from(p[0], p[1], p[2]), face, Hand.MAIN_HAND,
                        0.5f, 1.0f, 0.5f, false, false, sequence.incrementAndGet()));
                return true;
            }
            case "walk":
                throw new Exception("this client does not simulate movement");
            case "chat": {
                String text = (String) m.get("text");
                if (text.startsWith("/")) session.send(new ServerboundChatCommandPacket(text.substring(1)));
                else session.send(new ServerboundChatPacket(text, Instant.now().toEpochMilli(), 0L, null, 0, new BitSet(), 0));
                return true;
            }
            case "quit":
                new Thread(() -> {
                    try { Thread.sleep(50); } catch (InterruptedException ignored) { }
                    session.disconnect("quit");
                }).start();
                return true;
            default:
                throw new Exception("unknown op " + op);
        }
    }

    static int[] position(Map<String, Object> m) {
        List<?> p = (List<?>) m.get("pos");
        return new int[]{((Number) p.get(0)).intValue(), ((Number) p.get(1)).intValue(), ((Number) p.get(2)).intValue()};
    }

    public static void main(String[] args) throws Exception {
        String username = args[0];
        int port = Integer.parseInt(args[1]);
        Path names = Path.of(args[2]);
        List<String> lines = Files.readAllLines(names);
        JsonObject meta = GSON.fromJson(lines.get(0), JsonObject.class);
        blockStates = meta.get("blockStates").getAsInt();
        biomes = meta.get("biomes").getAsInt();
        stateNames = new String[blockStates];
        itemNames = new String[meta.get("items").getAsInt()];
        for (String line : lines.subList(1, lines.size())) {
            String[] fields = line.split("\t", 3);
            int id = Integer.parseInt(fields[1]);
            if (fields[0].equals("b")) stateNames[id] = fields[2];
            else itemNames[id] = fields[2].replace("minecraft:", "");
        }

        MinecraftProtocol protocol = new MinecraftProtocol(username);
        session = ClientNetworkSessionFactory.factory()
                .setRemoteSocketAddress(new InetSocketAddress("127.0.0.1", port))
                .setProtocol(protocol)
                .create();
        session.addListener(new SessionAdapter() {
            @Override
            public void packetReceived(Session s, Packet packet) {
                try {
                    if (System.getenv("RBW_TRACE") != null) send(event("packet", "name", packet.getClass().getSimpleName()));
                    handle(s, packet);
                } catch (Throwable error) {
                    send(event("error", "error", "handling " + packet.getClass().getSimpleName() + ": " + error));
                }
            }

            @Override
            public void disconnected(DisconnectedEvent event) {
                if (event.getCause() != null) send(event("error", "error", String.valueOf(event.getCause())));
                send(event("end", "reason", String.valueOf(event.getReason())));
                System.exit(0);
            }
        });
        session.connect();

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        String line;
        while ((line = in.readLine()) != null) {
            JsonObject request = GSON.fromJson(line, JsonObject.class);
            Map<String, Object> message = GSON.fromJson(request, Map.class);
            Map<String, Object> reply = new HashMap<>();
            reply.put("id", request.get("id").getAsInt());
            try {
                reply.put("result", operate(request.get("op").getAsString(), message));
            } catch (Throwable error) {
                reply.put("error", String.valueOf(error.getMessage() != null ? error.getMessage() : error));
            }
            send(reply);
        }
    }
}
