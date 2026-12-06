package cn.kunter.mybatis.pure.query;

import java.util.List;
import java.util.Objects;

/** 页面查询结果；未执行 COUNT 时 total 为 null。 */
public record PageResult<T>(List<T> records, Long total, long pageNo, long pageSize, boolean hasNext) {

    public PageResult {
        records = List.copyOf(Objects.requireNonNull(records));
        if (pageNo < 1 || pageSize < 1) {
            throw new IllegalArgumentException("分页结果的页码和页大小必须有效");
        }
    }
}
