package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.component.DataComponentType;
import io.github.livingtablectrl.seamkit.network.HandlerThread;
import io.github.livingtablectrl.seamkit.network.IPayloadContext;
import io.github.livingtablectrl.seamkit.network.Payloads;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Test mod shared by both loaders. Hosts the GameTests that run against the real game. */
public final class SeamTestMod {
    public static final String MOD_ID = "seamkit_testmod";
    /** The test mod's all-optional payload namespace. */
    public static final String OPTIONAL_NAMESPACE = "seamkit_testopt";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    /** The registry path of the note test block, its block entity type and its item. */
    public static final String NOTE_BLOCK_PATH = "note_block_test";

    /** The note component, held by the note test block's item. */
    public static final DataComponentType<Note> NOTE = Components.register(id("note"),
            b -> b.persistent(Note.CODEC).networkSynchronized(Note.STREAM_CODEC));

    /** The note test block; bound by the loader entrypoint. */
    public static final Bound<Block> NOTE_BLOCK = new Bound<>("note block");
    /** The note test block entity type; bound by the loader entrypoint. */
    public static final Bound<BlockEntityType<NoteTestBlockEntity>> NOTE_BLOCK_ENTITY =
            new Bound<>("note block entity type");
    /** The note test block's item; bound by the loader entrypoint. */
    public static final Bound<Item> NOTE_BLOCK_ITEM = new Bound<>("note block item");
    /** The loader's test seams; bound by the loader entrypoint. */
    public static final Bound<LoaderTestHooks> LOADER_HOOKS = new Bound<>("loader test hooks");

    /** The last pong the client received; read by the two-sided test. */
    public static final AtomicReference<Pong> LAST_PONG = new AtomicReference<>();

    /**
     * For every ping and ping_net the server handled, by nonce: the player its handler's context gave. Filled before
     * the pong is sent. Only the ping GameTest reads it, and it clears only its own nonces; an entry for any other
     * handled ping stays in the map.
     */
    public static final Map<String, Player> PING_PLAYERS = new ConcurrentHashMap<>();

    private SeamTestMod() {}

    public static void init() {
        LOGGER.info("{} loaded", MOD_ID);
        registerPayloads();
    }

    /** The test payloads: ping, ping_net, pong and blob in this mod's namespace, and hint in an optional one. */
    private static void registerPayloads() {
        Payloads.registrar(MOD_ID, "1")
                .playToServer(Ping.TYPE, Ping.STREAM_CODEC, (ping, context) -> answer(ping.nonce(), context))
                .playToClient(Pong.TYPE, Pong.STREAM_CODEC, (pong, context) -> LAST_PONG.set(pong))
                .playToClient(Blob.TYPE, Blob.STREAM_CODEC, (blob, context) -> {})
                .executesOn(HandlerThread.NETWORK)
                .playToServer(PingNet.TYPE, PingNet.STREAM_CODEC, (ping, context) -> answer(ping.nonce(), context));
        Payloads.registrar(OPTIONAL_NAMESPACE, "1").optional()
                .playToClient(Hint.TYPE, Hint.STREAM_CODEC, (hint, context) -> {});
    }

    /**
     * Records the context's player under the nonce, then replies with a pong saying whether the server handled the
     * ping on its own thread.
     */
    private static void answer(String nonce, IPayloadContext context) {
        PING_PLAYERS.put(nonce, context.player());
        boolean onMain = context.player().getServer().isSameThread();
        context.reply(new Pong(nonce, onMain));
    }

    public static ResourceLocation id(String path) {
        return Ids.of(MOD_ID, path);
    }

    /**
     * Called by each loader right after it created the block item: gives the item its default note.
     *
     * @param item the note block item
     */
    public static void noteBlockItemCreated(Item item) {
        Components.registerDefault(item, NOTE, Note.EMPTY);
    }

    /**
     * A game object that each loader entrypoint creates its own way and binds here.
     *
     * @param <T> the object type
     */
    public static final class Bound<T> implements Supplier<T> {
        private final String name;
        private volatile Supplier<? extends T> source;

        Bound(String name) {
            this.name = name;
        }

        /**
         * Binds the source, once.
         *
         * @param supplier the loader's supplier
         */
        public void bind(Supplier<? extends T> supplier) {
            if (source != null) {
                throw new IllegalStateException(name + " is already bound");
            }
            source = Objects.requireNonNull(supplier);
        }

        @Override
        public T get() {
            Supplier<? extends T> current = source;
            if (current == null) {
                throw new IllegalStateException(name + " is not bound yet");
            }
            return current.get();
        }
    }
}
