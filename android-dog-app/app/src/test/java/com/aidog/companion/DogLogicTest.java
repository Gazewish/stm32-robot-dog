package com.aidog.companion;

import com.aidog.companion.logic.DogAiEngine;
import com.aidog.companion.logic.DogProtocol;
import com.aidog.companion.model.DogMemory;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.*;

public class DogLogicTest {

    @Test
    public void protocolHexMatchesStm32Spec() {
        assertEquals(0x29, DogProtocol.findAction("sleep").hex);
        assertEquals(0x31, DogProtocol.findAction("stand").hex);
        assertEquals(0x40, DogProtocol.findAction("wag_tail").hex);
        assertEquals(0x43, DogProtocol.findAction("greet").hex);
        assertEquals(0x46, DogProtocol.findLed("breathe_on").hex);
        assertEquals(0x50, DogProtocol.BATTERY_TOGGLE.hex);
        assertNull(DogProtocol.findAction("unknown_cmd"));
    }

    @Test
    public void parseStructuredLlmTags() {
        String raw = "主人辛苦啦，我来给你摇摇尾巴！[ACTION:wag_tail][LED:breathe_on][MEMORY:habit|主人喜欢晚上复习数学]";
        DogAiEngine.ReplyResult r = DogAiEngine.parseTaggedReply(raw);
        assertEquals("主人辛苦啦，我来给你摇摇尾巴！", r.replyText);
        assertEquals("wag_tail", r.actionKey);
        assertEquals("breathe_on", r.ledMode);
        assertEquals("habit", r.memoryCategory);
        assertEquals("主人喜欢晚上复习数学", r.memoryContent);
    }

    @Test
    public void offlineEngineExtractsMemoryAndAction() {
        DogAiEngine.ReplyResult r = DogAiEngine.runLocalSmartEngine(
                "记住我最爱喝拿铁", "小墨", "主人", Collections.<DogMemory>emptyList());
        assertEquals("habit", r.memoryCategory);
        assertTrue(r.memoryContent.contains("拿铁"));
        assertEquals("wag_tail", r.actionKey);
    }
}
