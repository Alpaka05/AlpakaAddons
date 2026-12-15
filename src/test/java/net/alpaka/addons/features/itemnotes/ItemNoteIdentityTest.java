package net.alpaka.addons.features.itemnotes;

import net.alpaka.addons.features.itemprotection.ProtectedItems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which item a note belongs to: the uuid in Hypixel's custom data, read the way Item Protection
 * reads it, and the bits of the list of all notes that need no game.
 */
class ItemNoteIdentityTest {

    private static CompoundTag custom(String snbt) throws Exception {
        return TagParser.parseCompoundFully(snbt);
    }

    @Test
    void aWeaponByItsUuid() throws Exception {
        CompoundTag hyperion = custom("""
                {id:"HYPERION",uuid:"5b1c9f0e-3a47-4d2b-9c61-8e0f2d4a7b13",timestamp:1657654321000L,\
                modifier:"heroic",hot_potato_count:15,upgrade_level:5,\
                enchantments:{ultimate_wise:5,smite:7,critical:6},\
                ability_scroll:["IMPLOSION_SCROLL","SHADOW_WARP_SCROLL","WITHER_SHIELD_SCROLL"]}""");
        assertEquals("5b1c9f0e-3a47-4d2b-9c61-8e0f2d4a7b13", ProtectedItems.uuidOf(hyperion));
    }

    @Test
    void aPetByTheUuidInItsPetInfo() throws Exception {
        // In the Pets menu Hypixel keeps a pet's details as a JSON string, its uuid inside.
        CompoundTag pet = custom("""
                {id:"PET",petInfo:'{"type":"GOLDEN_DRAGON","active":false,"exp":2.5358785E7,"tier":"LEGENDARY",\
                "hideInfo":false,"heldItem":"PET_ITEM_TIER_BOOST","candyUsed":0,\
                "uuid":"c0ffee00-1234-4abc-9def-0123456789ab","uniqueId":"0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0",\
                "hideRightClick":false,"noMove":false}',timestamp:1700000000000L}""");
        assertEquals("c0ffee00-1234-4abc-9def-0123456789ab", ProtectedItems.uuidOf(pet));
    }

    @Test
    void theItemsOwnUuidComesBeforeThePets() throws Exception {
        CompoundTag pet = custom("""
                {id:"PET",uuid:"11111111-2222-4333-8444-555555555555",\
                petInfo:'{"type":"BEE","tier":"COMMON","uuid":"c0ffee00-1234-4abc-9def-0123456789ab"}'}""");
        assertEquals("11111111-2222-4333-8444-555555555555", ProtectedItems.uuidOf(pet));
    }

    @Test
    void stackableItemsAndMenuButtonsHaveNone() throws Exception {
        assertEquals("", ProtectedItems.uuidOf(custom("{id:\"ENCHANTED_DIAMOND\"}")));
        assertEquals("", ProtectedItems.uuidOf(custom("{id:\"PET\",petInfo:'{\"type\":\"BEE\",\"tier\":\"COMMON\"}'}")));
        assertEquals("", ProtectedItems.uuidOf(new CompoundTag()));
        // A uuid that is no text is not one.
        assertEquals("", ProtectedItems.uuidOf(custom("{id:\"HYPERION\",uuid:5}")));
    }

    @Test
    void whatTheListSaysAboutWhen() {
        ZoneId utc = ZoneOffset.UTC;
        long now = ZonedDateTime.of(2026, 12, 15, 18, 0, 0, 0, utc).toInstant().toEpochMilli();
        assertEquals("Just now", ItemNote.ago(now - 20_000, now, utc));
        assertEquals("Just now", ItemNote.ago(now + 5_000, now, utc), "a clock that went back is not the future");
        assertEquals("5m ago", ItemNote.ago(now - 5 * 60_000, now, utc));
        assertEquals("3h ago", ItemNote.ago(now - 3 * 3_600_000, now, utc));
        assertEquals("6d ago", ItemNote.ago(now - 6 * 86_400_000L, now, utc));
        assertEquals("Dec 1", ItemNote.ago(ZonedDateTime.of(2026, 12, 1, 9, 0, 0, 0, utc).toInstant().toEpochMilli(), now, utc));
        assertEquals("Nov 3, 2025", ItemNote.ago(ZonedDateTime.of(2025, 11, 3, 9, 0, 0, 0, utc).toInstant().toEpochMilli(), now, utc));
    }

    @Test
    void theSearchLooksAtTheNoteTheItemAndTheTag() {
        ItemNote note = new ItemNote("5b1c9f0e-3a47-4d2b-9c61-8e0f2d4a7b13", "for Kuudra\ndon't sell", NoteTag.GREEN, 1, 1,
                new ItemNote.Item("ASPECT_OF_THE_DRAGON", "§6Heroic Aspect of the Dragons", null));
        ItemNote pet = new ItemNote("c0ffee00-1234-4abc-9def-0123456789ab", "gift from X", NoteTag.NONE, 1, 1,
                new ItemNote.Item("PET_GOLDEN_DRAGON", "§7[Lvl 100] §6Golden Dragon", null));
        assertTrue(pet.matches(new String[]{"pet", "golden"}), "the id with its underscores as spaces");
        assertFalse(pet.matches(new String[]{"none"}), "no tag is not a tag called None");
        assertTrue(note.matches(new String[0]));
        assertTrue(note.matches(new String[]{"kuudra"}));
        assertTrue(note.matches(new String[]{"heroic", "sell"}), "every word, anywhere");
        assertTrue(note.matches(new String[]{"aspect", "dragon"}));
        assertTrue(note.matches(new String[]{"green"}));
        assertFalse(note.matches(new String[]{"6heroic"}), "color codes are not searched");
        assertFalse(note.matches(new String[]{"kuudra", "hyperion"}));
    }
}
