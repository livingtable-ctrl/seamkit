package io.github.livingtablectrl.seamkit.silentcheck;

import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/**
 * The silentCheck helper's dump (R232), shared by its Forge and Fabric parts. Once the dedicated server has started,
 * it writes what the server has registered into {@code <server dir>/silentcheck/} and stops the server. Every file
 * is UTF-8 with LF line ends, its lines sorted in {@code String} order, and is written to a temporary name and then
 * renamed, so a crash never leaves a partial file under the real name. Any exception goes, as a stack trace, into
 * {@code error.txt}; the server is stopped either way. The helper logs nothing.
 *
 * <p>This code is compiled only into the helper mod {@code seamkit_silentcheck}, never into the kit, and does not
 * see the kit's classes.
 */
public final class SilentCheckDump {
    private SilentCheckDump() {}

    /** What the dump needs from the loader. */
    public interface LoaderView {
        /** One line per network channel the loader knows, each starting with {@code channel }. */
        List<String> channels() throws ReflectiveOperationException;

        /**
         * Registries the loader keeps outside the vanilla registry access and root registry (R248), for example Forge
         * registries without a vanilla wrapper; none on a loader without such registries. The dump writes each one
         * whose id it has not already written.
         */
        List<ExtraRegistry> extraRegistries() throws ReflectiveOperationException;

        /** Whether the mod {@code seamkit} is loaded. */
        boolean kitLoaded();
    }

    /**
     * A registry from {@link LoaderView#extraRegistries()}: its id, its entry keys, and its tags by name, each with the
     * keys of its entries; written as the same line kinds as a vanilla registry.
     */
    public record ExtraRegistry(ResourceLocation id, Collection<ResourceLocation> keys,
            Map<ResourceLocation, Collection<ResourceLocation>> tags) {}

    /** Writes every dump file (or {@code error.txt}), then stops the server without waiting for itself. */
    public static void run(MinecraftServer server, LoaderView loader) {
        Path out = server.getServerDirectory().toPath().resolve("silentcheck");
        try {
            Files.createDirectories(out);
            write(out, "registries.txt", registries(server, loader.extraRegistries()));
            write(out, "channels.txt", loader.channels());
            write(out, "commands.txt", commands(server));
            write(out, "packs.txt", new ArrayList<>(server.getPackRepository().getSelectedIds()));
            write(out, "loaded.txt", List.of("seamkit=" + loader.kitLoaded()));
        } catch (Throwable t) {
            StringWriter trace = new StringWriter();
            t.printStackTrace(new PrintWriter(trace));
            try {
                Files.createDirectories(out);
                writeText(out, "error.txt", trace.toString().replace("\r\n", "\n"));
            } catch (IOException | RuntimeException ignored) {
                // Nothing left to report through; the check fails on the missing files instead.
            }
        } finally {
            // halt(true) would wait for the server thread, which is this thread.
            server.halt(false);
        }
    }

    /**
     * Every registry the server knows (its registry access, the built-in root registry, then the loader's extra
     * registries, each once by id): a line {@code <registry> registry}, then {@code <registry> key <entry>} per entry,
     * {@code <registry> tag #<tag>} per tag and {@code <registry> tag #<tag> has <entry>} per entry of each tag.
     */
    private static List<String> registries(MinecraftServer server, List<ExtraRegistry> extra) {
        Set<ResourceLocation> seen = new HashSet<>();
        List<String> lines = new ArrayList<>();
        server.registryAccess().registries().forEach(entry -> addRegistry(entry.value(), seen, lines));
        for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
            addRegistry(registry, seen, lines);
        }
        for (ExtraRegistry registry : extra) {
            addRegistry(registry.id(), registry.keys(), registry.tags(), seen, lines);
        }
        return lines;
    }

    /** A vanilla registry's lines: its keys, and its tags with the keys of their entries. */
    private static <T> void addRegistry(Registry<T> registry, Set<ResourceLocation> seen, List<String> lines) {
        ResourceLocation id = registry.key().location();
        Map<ResourceLocation, Collection<ResourceLocation>> tags = new TreeMap<>();
        registry.getTags().forEach(tag -> {
            List<ResourceLocation> members = new ArrayList<>();
            for (Holder<T> holder : tag.getSecond()) {
                members.add(holder.unwrapKey().orElseThrow(() -> new IllegalStateException("Tag #"
                        + tag.getFirst().location() + " of registry " + id + " holds an entry without a key"))
                        .location());
            }
            tags.put(tag.getFirst().location(), members);
        });
        addRegistry(id, registry.keySet(), tags, seen, lines);
    }

    private static void addRegistry(ResourceLocation id, Collection<ResourceLocation> keys,
            Map<ResourceLocation, Collection<ResourceLocation>> tags, Set<ResourceLocation> seen, List<String> lines) {
        if (!seen.add(id)) {
            return;
        }
        lines.add(id + " registry");
        for (ResourceLocation key : keys) {
            lines.add(id + " key " + key);
        }
        for (Map.Entry<ResourceLocation, Collection<ResourceLocation>> tag : tags.entrySet()) {
            lines.add(id + " tag #" + tag.getKey());
            for (ResourceLocation member : tag.getValue()) {
                lines.add(id + " tag #" + tag.getKey() + " has " + member);
            }
        }
    }

    /**
     * Every command path (R251): one line per node of the dispatcher's tree below the root, reached through
     * {@code getChildren()} only (never through a redirect), the names on the path joined by a space, an argument as
     * {@code <name>}. A node already on the path is listed but not entered again, so a cycle cannot loop.
     */
    private static List<String> commands(MinecraftServer server) {
        List<String> lines = new ArrayList<>();
        walk(server.getCommands().getDispatcher().getRoot(), "", Collections.newSetFromMap(new IdentityHashMap<>()),
                lines);
        return lines;
    }

    /** Lists {@code node}'s children under {@code path} and walks each; {@code onPath} holds the nodes above. */
    private static <S> void walk(CommandNode<S> node, String path, Set<CommandNode<?>> onPath, List<String> lines) {
        if (!onPath.add(node)) {
            return;
        }
        for (CommandNode<S> child : node.getChildren()) {
            String name = child instanceof ArgumentCommandNode ? "<" + child.getName() + ">" : child.getName();
            String childPath = path.isEmpty() ? name : path + " " + name;
            lines.add(childPath);
            walk(child, childPath, onPath, lines);
        }
        onPath.remove(node);
    }

    /** Sorts the lines and writes them, one per line. */
    private static void write(Path dir, String name, List<String> lines) throws IOException {
        List<String> sorted = new ArrayList<>(lines);
        Collections.sort(sorted);
        StringBuilder text = new StringBuilder();
        for (String line : sorted) {
            text.append(line).append('\n');
        }
        writeText(dir, name, text.toString());
    }

    /** Writes to {@code <name>.tmp}, then renames it to {@code name}. */
    private static void writeText(Path dir, String name, String text) throws IOException {
        Path tmp = dir.resolve(name + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        Files.move(tmp, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
