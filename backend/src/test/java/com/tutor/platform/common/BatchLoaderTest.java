package com.tutor.platform.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BatchLoader 入参上限与空集合回归：999/1000 正常，1001 拒绝，null/空集合返回空 Map。
 */
class BatchLoaderTest {

    @Test
    @DisplayName("999 个 id：正常批量查询并回填")
    void nineHundredNinetyNineIdsWorks() {
        assertBatchLoads(999);
    }

    @Test
    @DisplayName("1000 个 id：正常批量查询并回填")
    void oneThousandIdsWorks() {
        assertBatchLoads(1000);
    }

    @Test
    @DisplayName("1001 个 id：抛 IllegalArgumentException，提示按 1000 分批")
    void oneThousandAndOneIdsRejected() {
        AtomicInteger calls = new AtomicInteger();
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> BatchLoader.load(ids(1001), batch -> {
                    calls.incrementAndGet();
                    return List.of();
                }, Row::id));

        assertTrue(ex.getMessage().contains("1000"), ex.getMessage());
        assertTrue(ex.getMessage().contains("请分批调用 BatchLoader"), ex.getMessage());
        assertEquals(0, calls.get(), "超过上限时不应执行批量查询");
    }

    @Test
    @DisplayName("null / 空集合：返回空 Map，不执行批量查询")
    void nullOrEmptyIdsReturnEmptyMap() {
        AtomicInteger calls = new AtomicInteger();
        Function<Collection<Integer>, List<Row>> query = batch -> {
            calls.incrementAndGet();
            return List.of();
        };

        assertTrue(BatchLoader.<Integer, Row>load(null, query, Row::id).isEmpty());
        assertTrue(BatchLoader.load(Collections.<Integer>emptyList(), query, Row::id).isEmpty());
        assertTrue(BatchLoader.load(Collections.<Integer>singletonList(null), query, Row::id).isEmpty());
        assertEquals(0, calls.get());
    }

    private static void assertBatchLoads(int size) {
        AtomicInteger calls = new AtomicInteger();
        Function<Collection<Integer>, List<Row>> query = batch -> {
            calls.incrementAndGet();
            assertEquals(size, batch.size());
            return batch.stream().map(Row::new).toList();
        };

        Map<Integer, Row> result = BatchLoader.load(ids(size), query, Row::id);

        assertEquals(size, result.size());
        assertEquals(1, calls.get());
    }

    private static List<Integer> ids(int size) {
        return IntStream.rangeClosed(1, size).boxed().toList();
    }

    private record Row(Integer id) {
    }
}
