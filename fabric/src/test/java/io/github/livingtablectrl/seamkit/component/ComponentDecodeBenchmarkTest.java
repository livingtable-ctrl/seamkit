package io.github.livingtablectrl.seamkit.component;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.compat.Ids;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Times {@link Components#get} on a stack holding a record. Excluded unless run with -PincludeBenchmarks. */
@Tag("benchmark")
class ComponentDecodeBenchmarkTest {
    record Note(String text, int pages) {
        static final Codec<Note> CODEC = RecordCodecBuilder.create(i -> i.group(
                        Codec.STRING.fieldOf("text").forGetter(Note::text),
                        Codec.INT.fieldOf("pages").forGetter(Note::pages))
                .apply(i, Note::new));
    }

    @Test
    void decodeCost() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        DataComponentType<Note> type =
                Components.register(Ids.of("seamkit_bench", "note"), b -> b.persistent(Note.CODEC));
        ItemStack stack = new ItemStack(Items.PAPER);
        Components.set(stack, type, new Note("benchmark text", 7));

        Note last = null;
        for (int i = 0; i < 100_000; i++) {
            last = Components.get(stack, type);
        }
        long start = System.nanoTime();
        for (int i = 0; i < 1_000_000; i++) {
            last = Components.get(stack, type);
        }
        long elapsed = System.nanoTime() - start;
        System.out.println("BENCHMARK Components.get decode: " + (elapsed / 1_000_000) + " ns/call");
        assertEquals(new Note("benchmark text", 7), last);
    }

    @Test
    void decodeCostWithRegistryOps() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        RegistryAccess access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        net.minecraft.nbt.Tag stored = Note.CODEC
                .encodeStart(NbtOps.INSTANCE, new Note("benchmark text", 7))
                .result()
                .orElseThrow();
        CompoundTag holder = new CompoundTag();
        holder.put("seamkit_bench:note", stored);

        Note last = null;
        for (int i = 0; i < 100_000; i++) {
            last = parseWithRegistryOps(access, holder);
        }
        long start = System.nanoTime();
        for (int i = 0; i < 1_000_000; i++) {
            last = parseWithRegistryOps(access, holder);
        }
        long elapsed = System.nanoTime() - start;
        System.out.println("BENCHMARK RegistryOps.create + parse: " + (elapsed / 1_000_000) + " ns/call");
        assertEquals(new Note("benchmark text", 7), last);
    }

    private static Note parseWithRegistryOps(RegistryAccess access, CompoundTag holder) {
        RegistryOps<net.minecraft.nbt.Tag> ops = RegistryOps.create(NbtOps.INSTANCE, access);
        return Note.CODEC.parse(ops, holder.get("seamkit_bench:note")).result().orElseThrow();
    }
}
