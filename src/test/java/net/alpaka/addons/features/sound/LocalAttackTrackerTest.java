package net.alpaka.addons.features.sound;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalAttackTrackerTest {

    /** A blaze's box, standing on the origin. */
    private static final AABB BLAZE = new AABB(-0.3, 0.0, -0.3, 0.3, 1.8, 0.3);

    @Test
    void aRecentSwingAtAnEntityWhereTheSoundPlaysCounts() {
        assertTrue(LocalAttackTracker.counts(1_000L, 2_000L, BLAZE, 0.0, 0.0, 0.0));
        assertTrue(LocalAttackTracker.counts(1_000L, 6_000L, BLAZE, 2.2, 0.0, 0.0));
    }

    @Test
    void anOldSwingOrAFarSoundDoesNotCount() {
        assertFalse(LocalAttackTracker.counts(1_000L, 6_001L, BLAZE, 0.0, 0.0, 0.0));
        assertFalse(LocalAttackTracker.counts(1_000L, 2_000L, BLAZE, 2.4, 0.0, 0.0));
    }

    /**
     * SoundEngine.play runs on the sound thread with Raise Sound Limit Simplified. A level reached from
     * there is one step away from an entity search, which corrupts the entity lists of the client thread.
     */
    @Test
    void theSoundPathNeverTouchesTheLevel() throws IOException {
        List<String> found = new ArrayList<>();
        for (String name : List.of("net/alpaka/addons/features/sound/LocalAttackTracker",
                "net/alpaka/addons/mixin/SoundEngineMixin")) {
            ClassNode node = new ClassNode();
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(name + ".class")) {
                assertNotNull(in, name);
                new ClassReader(in).accept(node, 0);
            }
            for (var method : node.methods) {
                for (var insn : method.instructions) {
                    if (insn instanceof MethodInsnNode call && (call.name.startsWith("getEntit")
                            || call.name.equals("hasEntities") || call.name.equals("level")
                            || call.owner.endsWith("/ClientLevel") || call.owner.endsWith("/Level"))) {
                        found.add(node.name + "." + method.name + " -> " + call.owner + "." + call.name);
                    }
                }
            }
        }
        assertEquals(List.of(), found);
    }
}
