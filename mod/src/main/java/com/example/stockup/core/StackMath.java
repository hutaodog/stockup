package com.example.stockup.core;

/**
 * 容量与数量换算（纯 Java）。
 *
 * <p>口径来自视频反推 + 任务书：1 格 = 64 个，27 格 = 1728（1 盒）。
 * 入库 GUI 底部 `红石方块 5,183 / 8,640`：8640 = 5×1728（5 个桶的容量），
 * 放满一整桶后 10,368 = 6×1728，差值 1728 就是一桶。
 */
public final class StackMath {

    private StackMath() {
    }

    /** 1 格 = 64 个。 */
    public static final int ITEMS_PER_SLOT = 64;
    /** 1 盒（潜影盒）= 27 格。 */
    public static final int SLOTS_PER_BOX = 27;
    /** 1 盒 = 1728 个。 */
    public static final long ITEMS_PER_BOX = (long) ITEMS_PER_SLOT * SLOTS_PER_BOX;
    /** 1 组 = 64 个。 */
    public static final int ITEMS_PER_STACK = 64;

    /** 容器总容量 = 格数 × 64。 */
    public static long capacityOfSlots(int slots) {
        return (long) slots * ITEMS_PER_SLOT;
    }

    /** 缺数 = need − delivered，下限 0（delivered ≥ need 即已完成）。 */
    public static long missing(long need, long delivered) {
        long m = need - delivered;
        return m > 0L ? m : 0L;
    }

    /** delivered ≥ need 判已完成。 */
    public static boolean isComplete(long need, long delivered) {
        return delivered >= need;
    }

    /** 千分位，如 8640 → {@code 8,640}（检索面板/统计用；HUD 里不带千分位）。 */
    public static String grouped(long n) {
        boolean negative = n < 0L;
        String digits = Long.toString(negative ? -n : n);
        StringBuilder sb = new StringBuilder(digits.length() + 4);
        int count = 0;
        for (int i = digits.length() - 1; i >= 0; i--) {
            sb.append(digits.charAt(i));
            if (++count % 3 == 0 && i > 0) {
                sb.append(',');
            }
        }
        if (negative) {
            sb.append('-');
        }
        return sb.reverse().toString();
    }

    /** 人性化换算，如 2510 → {@code 1盒 12组 14个}；为 0 时返回 {@code 0个}。 */
    public static String humanize(long items) {
        if (items <= 0L) {
            return "0个";
        }
        long box = items / ITEMS_PER_BOX;
        long rem = items % ITEMS_PER_BOX;
        long stack = rem / ITEMS_PER_STACK;
        long single = rem % ITEMS_PER_STACK;
        StringBuilder sb = new StringBuilder();
        if (box > 0L) {
            sb.append(box).append("盒");
        }
        if (stack > 0L) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(stack).append("组");
        }
        if (single > 0L) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(single).append("个");
        }
        return sb.toString();
    }

    /** 检索面板底行：{@code 红石方块 5,183 / 8,640}。 */
    public static String panelLine(String categoryName, long used, long capacity) {
        return categoryName + " " + grouped(used) + " / " + grouped(capacity);
    }

    /** 1 格 = 64 个 的说明文本（GUI 里的提示用）。 */
    public static String capacityHint(long capacity) {
        return grouped(capacity) + " = " + (capacity / ITEMS_PER_BOX) + " 盒 × " + ITEMS_PER_BOX;
    }
}
