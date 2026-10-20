package com.example.stockup;

import com.example.stockup.core.Contract;
import com.example.stockup.core.SortMode;
import com.example.stockup.core.TaskBoardModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 备货任务大图的数据模型：筛选三态、排序、超额、空态。 */
class TaskBoardModelTest {

    private static Contract.TaskDto task(String id, String nameZh, long need, long delivered, long confirmed,
                                         boolean done) {
        return new Contract.TaskDto(id, nameZh, need, need / 4, delivered, confirmed,
                need / 1728, (need % 1728) / 64, need % 64, done);
    }

    private static List<Contract.TaskDto> sample() {
        List<Contract.TaskDto> tasks = new ArrayList<>();
        tasks.add(task("minecraft:dirt", "泥土", 12094, 0, 0, false));
        tasks.add(task("minecraft:stone", "石头", 3520, 100, 0, false));
        tasks.add(task("minecraft:sand", "沙子", 314, 576, 0, false));   // 超额 262，已完成
        tasks.add(task("minecraft:ice", "冰", 1102, 1102, 1102, true));
        return tasks;
    }

    @Test
    @DisplayName("③ 筛选三态与条数：全部 / 未完成 / 已完成")
    void filterCountsAndLists() {
        TaskBoardModel all = TaskBoardModel.build(sample(), TaskBoardModel.Filter.ALL, SortMode.MISSING_DESC);
        assertEquals(4, all.allCount());
        assertEquals(2, all.undoneCount());
        assertEquals(2, all.doneCount());
        assertEquals(4, all.entries().size());
        assertEquals(4, all.count(TaskBoardModel.Filter.ALL));
        assertEquals(2, all.count(TaskBoardModel.Filter.UNDONE));
        assertEquals(2, all.count(TaskBoardModel.Filter.DONE));
        assertEquals("全部 (4)", all.filterLabel(TaskBoardModel.Filter.ALL));
        assertEquals("未完成 (2)", all.filterLabel(TaskBoardModel.Filter.UNDONE));
        assertEquals("已完成 (2)", all.filterLabel(TaskBoardModel.Filter.DONE));

        TaskBoardModel undone = TaskBoardModel.build(sample(), TaskBoardModel.Filter.UNDONE, SortMode.MISSING_DESC);
        assertEquals(2, undone.entries().size());
        assertTrue(undone.entries().stream().noneMatch(TaskBoardModel.Entry::done));
        assertEquals(4, undone.allCount(), "计数不随筛选变化（页签上要显示全局条数）");

        TaskBoardModel done = TaskBoardModel.build(sample(), TaskBoardModel.Filter.DONE, SortMode.MISSING_DESC);
        assertEquals(2, done.entries().size());
        assertTrue(done.entries().stream().allMatch(TaskBoardModel.Entry::done));

        assertEquals(TaskBoardModel.Filter.UNDONE, TaskBoardModel.Filter.ALL.next());
        assertEquals(TaskBoardModel.Filter.DONE, TaskBoardModel.Filter.UNDONE.next());
        assertEquals(TaskBoardModel.Filter.ALL, TaskBoardModel.Filter.DONE.next());
    }

    @Test
    @DisplayName("④ 排序：缺降序 + 完成沉底；按名称升序")
    void sorting() {
        TaskBoardModel byMissing = TaskBoardModel.build(sample(), TaskBoardModel.Filter.ALL,
                SortMode.MISSING_DESC);
        List<String> ids = new ArrayList<>();
        for (TaskBoardModel.Entry e : byMissing.entries()) {
            ids.add(e.materialId());
        }
        // 未完成：泥土缺 12094 > 石头缺 3420；完成项沉底（沙子、冰）
        assertEquals("minecraft:dirt", ids.get(0));
        assertEquals("minecraft:stone", ids.get(1));
        assertTrue(ids.indexOf("minecraft:sand") > 1, "完成项必须沉底：" + ids);
        assertTrue(ids.indexOf("minecraft:ice") > 1, "完成项必须沉底：" + ids);

        TaskBoardModel byName = TaskBoardModel.build(sample(), TaskBoardModel.Filter.ALL, SortMode.NAME);
        List<String> names = new ArrayList<>();
        for (TaskBoardModel.Entry e : byName.entries()) {
            names.add(e.name());
        }
        List<String> sorted = new ArrayList<>(names);
        sorted.sort(String::compareTo);
        assertEquals(sorted, names, "按名称排序：" + names);
    }

    @Test
    @DisplayName("⑤ 超额显示值：delivered > need 时给出超额量，不截断")
    void overageValues() {
        TaskBoardModel model = TaskBoardModel.build(sample(), TaskBoardModel.Filter.ALL, SortMode.MISSING_DESC);
        TaskBoardModel.Entry sand = model.find("minecraft:sand");

        assertNotNull(sand);
        assertEquals(576L, sand.delivered());
        assertEquals(314L, sand.need());
        assertEquals(262L, sand.overage());
        assertTrue(sand.hasOverage());
        assertEquals("超额 262", sand.overageText());
        assertEquals("576 / 314", sand.progressText());
        assertEquals("✓ 已完成", sand.missingText());
        assertEquals(0L, sand.missing());
        assertTrue(sand.hintText().contains("超额 262"));

        TaskBoardModel.Entry dirt = model.find("minecraft:dirt");
        assertFalse(dirt.hasOverage());
        assertEquals("", dirt.overageText());
        assertEquals("缺 12,094", dirt.missingText());
        assertEquals("0 / 12,094", dirt.progressText());
        assertEquals(0.0, dirt.progress(), 1e-9);

        TaskBoardModel.Entry stone = model.find("minecraft:stone");
        assertEquals(100.0 / 3520.0, stone.progress(), 1e-9);
        assertEquals(1.0, model.find("minecraft:ice").progress(), 1e-9, "备满就是 1.0");

        assertNull(model.find("minecraft:not_there"));
    }

    @Test
    @DisplayName("空态文案：没连上 / 没任务 / 筛选后为空 三种都说清楚")
    void emptyStates() {
        assertTrue(TaskBoardModel.empty().isEmpty());
        assertEquals("连不上网页端，检查 config/stockup.json 里的 baseUrl / token",
                TaskBoardModel.empty().emptyText(false, false));
        assertEquals("网页端还没有派给你的备货任务（先去网页认领）",
                TaskBoardModel.empty().emptyText(true, false));
        assertEquals("当前筛选下没有材料", TaskBoardModel.empty().emptyText(true, true));

        TaskBoardModel noTasks = TaskBoardModel.build(List.of(), TaskBoardModel.Filter.ALL, SortMode.MISSING_DESC);
        assertTrue(noTasks.isEmpty());
        assertEquals(0, noTasks.allCount());
        assertEquals("全部 (0)", noTasks.filterLabel(TaskBoardModel.Filter.ALL));

        TaskBoardModel fromNull = TaskBoardModel.build(null, null, null);
        assertEquals(0, fromNull.allCount());
        assertEquals(TaskBoardModel.Filter.ALL, fromNull.filter());
        assertEquals(SortMode.MISSING_DESC, fromNull.sort(), "null 参数都回默认，不许 NPE");
    }

    @Test
    @DisplayName("界面上每行要显示的文本都能一次拿全（图标 id / 名称 / 已有-需 / 缺 / 超额）")
    void rowTextsAreComplete() {
        TaskBoardModel model = TaskBoardModel.build(sample(), TaskBoardModel.Filter.DONE, SortMode.MISSING_DESC);
        TaskBoardModel.Entry ice = model.find("minecraft:ice");
        assertEquals("minecraft:ice", ice.materialId());
        assertEquals("冰", ice.name());
        assertEquals("1,102 / 1,102", ice.progressText());
        assertEquals("✓ 已完成", ice.missingText());
        assertEquals("", ice.overageText());
        assertEquals("", ice.hintText(), "备满且已确认 → 没有任何小字");
        assertEquals(0L, ice.overage());
    }
}
