package io.github.livingtablectrl.seamkit.network;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import net.minecraft.network.protocol.PacketFlow;

/**
 * Computes the version string of a namespace's channel: {@code <mod's protocol version>-<8 hex digits>}. The digits
 * are the start of a SHA-256 hash of the payload set, so two sides with different payloads (or different directions
 * or optional flags) get different versions even when the mod's version string is the same.
 *
 * <p>The hashed text is the line {@value #WIRE_VERSION} (Seam Kit's own wire format version), then one line per
 * payload, sorted by id: {@code <id>|<directions>|<optional>}, where the directions are {@code S} (serverbound
 * only), {@code C} (clientbound only) or {@code SC} (both), and optional is {@code true} or {@code false}. Lines are
 * joined with {@code \n}, with no trailing newline, and encoded as UTF-8. The handler thread is not hashed: it only
 * changes local behaviour.
 *
 * <p>Internal: {@link Payloads#freeze} uses it for the versions it hands to the loader backend (only the Forge backend
 * calls that, as Fabric has no network backend until Task 11); not a stable API for other mods.
 */
public final class ProtocolHash {
    /** Seam Kit's own wire format version, the first line of every hashed text. */
    public static final String WIRE_VERSION = "seamkit-net:1";

    private ProtocolHash() {}

    /**
     * The channel version for a payload set.
     *
     * @param protocolVersion the mod's protocol version, from {@link Payloads#registrar}
     * @param regs the namespace's registrations, in any order
     * @return {@code protocolVersion + "-" +} the first 8 lowercase hex digits of the hash
     * @throws NullPointerException if an argument or a registration is null
     * @throws IllegalArgumentException if two registrations have the same id
     */
    public static String versionFor(String protocolVersion, Collection<PayloadRegistration<?>> regs) {
        Objects.requireNonNull(protocolVersion, "protocolVersion");
        Objects.requireNonNull(regs, "regs");
        Map<String, PayloadRegistration<?>> byId = new TreeMap<>();
        for (PayloadRegistration<?> reg : regs) {
            Objects.requireNonNull(reg, "registration");
            String id = reg.type().id().toString();
            if (byId.putIfAbsent(id, reg) != null) {
                throw new IllegalArgumentException("Payload " + id + " appears twice in one payload set");
            }
        }
        StringBuilder text = new StringBuilder(WIRE_VERSION);
        for (Map.Entry<String, PayloadRegistration<?>> entry : byId.entrySet()) {
            PayloadRegistration<?> reg = entry.getValue();
            text.append('\n').append(entry.getKey())
                    .append('|').append(directions(reg))
                    .append('|').append(reg.optional());
        }
        return protocolVersion + "-" + HexFormat.of().formatHex(sha256(text.toString()), 0, 4);
    }

    private static String directions(PayloadRegistration<?> reg) {
        String serverbound = reg.flows().contains(PacketFlow.SERVERBOUND) ? "S" : "";
        String clientbound = reg.flows().contains(PacketFlow.CLIENTBOUND) ? "C" : "";
        return serverbound + clientbound;
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            // Every Java runtime must provide SHA-256.
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
