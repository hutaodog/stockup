package com.example.stockup;

import com.example.stockup.core.StackMath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 容量换算：1 格 = 64 个，27 格 = 1728（视频里 8,640 → 10,368 的差值就是一桶）。 */
class StackMathTest {

    @Test
    @DisplayName("1 格 = 64，27 格 = 1728，5 桶 = 8640，6 桶 = 10368")
    void boxMathMatchesVideoReadings() {
        assertEquals(64, StackMath.ITEMS_PER_SLOT);
        assertEquals(27, StackMath.SLOTS_PER_BOX);
        assertEquals(1728L, StackMath.ITEMS_PER_BOX);
        assertEquals(1728L, StackMath.capacityOfSlots(27));
        assertEquals(3456L, StackMath.capacityOfSlots(54), "大箱子 54 格 = 3456");
        assertEquals(8640L, StackMath.capacityOfSlots(5 * 27));
        assertEquals(10368L, StackMath.capacityOfSlots(6 * 27));
        assertEquals(1728L, StackMath.capacityOfSlots(6 * 27) - StackMath.capacityOfSlots(5 * 27),
                "放满一整桶的增量正好 1728");
    }

    @Test
    @DisplayName("缺数 = need − delivered；delivered ≥ need 判已完成")
    void missingAndComplete() {
        assertEquals(2218L, StackMath.missing(2510, 292));
        assertEquals(11407L, StackMath.missing(11407, 0));
        assertEquals(0L, StackMath.missing(1102, 1102), "刚好备满 → 缺 0");
        assertEquals(0L, StackMath.missing(1102, 1200), "超备也不显示负数");
        assertTrue(StackMath.isComplete(1102, 1102));
        assertTrue(StackMath.isComplete(82, 100));
        assertFalse(StackMath.isComplete(12094, 0));
        assertFalse(StackMath.isComplete(2510, 2509));
    }

    @Test
    @DisplayName("人性化换算：2510 → 1盒 12组 14个")
    void humanizeMatchesVideo() {
        assertEquals("1盒 12组 14个", StackMath.humanize(2510));
        assertEquals("1盒 12组 14个", StackMath.humanize(1 * 1728 + 12 * 64 + 14));
        assertEquals("17组 59个", StackMath.humanize(1147));
        assertEquals("1盒", StackMath.humanize(1728));
        assertEquals("14个", StackMath.humanize(14));
        assertEquals("0个", StackMath.humanize(0));
        assertEquals("0个", StackMath.humanize(-3));
    }

    @Test
    @DisplayName("千分位：8640 → 8,640；面板底行 红石方块 5,183 / 8,640")
    void groupedAndPanelLine() {
        assertEquals("8,640", StackMath.grouped(8640));
        assertEquals("5,183", StackMath.grouped(5183));
        assertEquals("1,728", StackMath.grouped(1728));
        assertEquals("235,951", StackMath.grouped(235951));
        assertEquals("999", StackMath.grouped(999));
        assertEquals("1,000", StackMath.grouped(1000));
        assertEquals("0", StackMath.grouped(0));
        assertEquals("-1,234", StackMath.grouped(-1234));
        assertEquals("红石方块 5,183 / 8,640", StackMath.panelLine("红石方块", 5183, 8640));
    }
}
