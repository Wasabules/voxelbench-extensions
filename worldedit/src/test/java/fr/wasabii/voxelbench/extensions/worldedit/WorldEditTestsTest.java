package fr.wasabii.voxelbench.extensions.worldedit;

import fr.wasabii.voxelBench.api.TestDescriptor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldEditTestsTest {

    @Test
    void fillBox_sitsAboveTheZone_centredInXZ() {
        Box b = Box.above(100, 64, -50, 64, -64, 319);
        assertEquals(66, b.y0); // two blocks above the zone
        assertEquals(68, b.x0);
        assertEquals(-82, b.z0);
        assertEquals(64 * 64 * 64, b.volume());
    }

    @Test
    void fillBox_comesDownFromTheTopOfTheWorld() {
        Box b = Box.above(0, 300, 0, 64, -64, 319);
        assertEquals(319, b.y1());
        assertEquals(256, b.y0);
    }

    @Test
    void box_neverTallerThanTheWorld() {
        Box b = Box.above(0, 10, 0, 128, 0, 99); // a world 100 blocks high
        assertEquals(100, b.size);
        assertEquals(0, b.y0);
        assertEquals(99, b.y1());
    }

    @Test
    void pasteTarget_isBesideTheSource_withoutOverlap() {
        Box source = Box.around(0, 64, 0, 48, -64, 319);
        Box target = source.besideX();
        assertTrue(target.x0 > source.x1(), "the paste must not overwrite its own source");
        assertEquals(source.x1() + 1 + Box.PASTE_GAP, target.x0);
        assertEquals(source.y0, target.y0);
        assertEquals(source.z0, target.z0);
        assertEquals(source.size, target.size);
    }

    @Test
    void sourceBox_isCentredVertically_andClamped() {
        assertEquals(40, Box.around(0, 64, 0, 48, -64, 319).y0);
        assertEquals(-64, Box.around(0, -60, 0, 48, -64, 319).y0);
    }

    @Test
    void blockIds_getTheMinecraftNamespace() {
        assertEquals("minecraft:stone", FillTest.blockId("stone"));
        assertEquals("minecraft:oak_planks", FillTest.blockId(" OAK_PLANKS "));
        assertEquals("custom:thing", FillTest.blockId("custom:thing"));
    }

    @Test
    void descriptors_haveOnePrimaryMetric() {
        Engine we = new Engine("WorldEdit", "7.3.0", false);
        TestDescriptor fill = FillTest.descriptor("0.1.0", () -> we);
        TestDescriptor paste = PasteTest.descriptor("0.1.0", () -> we);
        assertEquals("worldedit.fill", fill.getId());
        assertEquals("worldedit.paste", paste.getId());
        assertEquals(1, fill.getMetrics().stream().filter(m -> m.isPrimary()).count());
        assertEquals(1, paste.getMetrics().stream().filter(m -> m.isPrimary()).count());
    }
}
