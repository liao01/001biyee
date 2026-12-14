package com.jiawa.lyw.travelogue.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TravelogueDraftTests {
    @Test
    void publishRequiresExplicitConfirmationAndMatchingVersion() {
        var draft = new TravelogueDraft(1, 10, 42, "标题", "正文", "run-1", "model", 1, null);
        assertThrows(IllegalArgumentException.class, () -> draft.preparePublication(42, 1, false));
        assertThrows(IllegalStateException.class, () -> draft.preparePublication(42, 2, true));
        assertThrows(IllegalArgumentException.class, () -> draft.preparePublication(99, 1, true));
        assertEquals("正文", draft.preparePublication(42, 1, true).content());
    }
}
