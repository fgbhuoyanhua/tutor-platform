package com.tutor.platform.common;

import java.io.Serializable;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * 批量查询回填工具：把一组 id 一次性查成 Map，避免在循环里逐条 selectById。
 *
 * <p>约定：
 * <ul>
 *   <li>只走 MyBatis-Plus 的 selectBatchIds，不混用 selectList(in(...))，避免逻辑删除配置下语义不一致；</li>
 *   <li>调用方只按 id 取 Map，不依赖返回顺序；selectBatchIds 本身也不保证顺序；</li>
 *   <li>null / 空集合 / 全是 null 的 id 直接返回空 Map，绝不拼出 IN ()；</li>
 *   <li>单次批量查询的 id 数量上限为 1000：超过会抛 IllegalArgumentException，
 *       调用方需自行按 1000 分批，避免 selectBatchIds 拼出超长 IN 导致报错或严重变慢；</li>
 *   <li>重复 id 会去重；查不到的 id 取出来是 null，和原来 selectById 查不到的行为一致。</li>
 * </ul>
 */
public final class BatchLoader {

    private static final int MAX_BATCH_SIZE = 1000;

    private BatchLoader() {
    }

    public static <ID extends Serializable, T> Map<ID, T> load(
            Collection<ID> ids,
            Function<Collection<ID>, List<T>> batchQuery,
            Function<T, ID> idGetter) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        // 注意：MyBatis-Plus selectBatchIds 受 IN 条数上限约束（默认 1000），
        // 本项目单页量级远低于该值；若将来批量查全表需按 1000 分批。
        List<ID> distinctIds = ids.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (distinctIds.isEmpty()) {
            return Collections.emptyMap();
        }
        if (distinctIds.size() > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException(
                    "批量查询 id 数量超过 " + MAX_BATCH_SIZE + "，请分批调用 BatchLoader");
        }

        List<T> rows = batchQuery.apply(distinctIds);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<ID, T> result = new LinkedHashMap<>(Math.max(16, rows.size() * 2));
        for (T row : rows) {
            if (row == null) {
                continue;
            }
            ID id = idGetter.apply(row);
            if (id != null) {
                result.put(id, row);
            }
        }
        return result;
    }
}
