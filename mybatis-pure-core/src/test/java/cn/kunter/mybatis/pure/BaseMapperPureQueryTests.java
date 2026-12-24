package cn.kunter.mybatis.pure;

import cn.kunter.mybatis.pure.query.BatchQueryRequest;
import cn.kunter.mybatis.pure.query.PageRequest;
import cn.kunter.mybatis.pure.query.PageResult;
import cn.kunter.mybatis.pure.query.QuerySpec;
import org.junit.jupiter.api.Test;
import org.mybatis.dynamic.sql.BasicColumn;
import org.mybatis.dynamic.sql.SqlColumn;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mybatis.dynamic.sql.SqlBuilder.*;

/** Pure 页面分页、游标批读和 DTO 转换测试。 */
class BaseMapperPureQueryTests extends PureTestSupport {

    @Test
    void pageUsesSharedConditionsStableSortAndOptionalCount() {
        insertSeries(5);
        QuerySpec spec = tenantSpec("T1").orderBy(idColumn());
        PageResult<PureEntity> first = mapper.selectPage(spec, PageRequest.of(1, 2));
        assertEquals(4, first.total());
        assertEquals(List.of(1L, 2L), first.records().stream().map(item -> item.id).toList());
        assertTrue(first.hasNext());

        PageResult<PureEntity> last = mapper.selectPage(spec, PageRequest.of(2, 2));
        assertEquals(List.of(3L, 5L), last.records().stream().map(item -> item.id).toList());
        assertFalse(last.hasNext());

        PageResult<PureEntity> withoutCount = mapper.selectPage(spec, PageRequest.of(1, 2, false));
        assertNull(withoutCount.total());
        assertEquals(2, withoutCount.records().size());
        assertTrue(withoutCount.hasNext());
        assertFalse(mapper.selectPage(spec, PageRequest.of(2, 2, false)).hasNext());

        assertEquals(0, mapper.selectPage(tenantSpec("NONE").orderBy(idColumn()), PageRequest.of(1, 10)).total());
        assertThrows(IllegalArgumentException.class, () -> mapper.selectPage(tenantSpec("T1"), PageRequest.of(1, 10)));
        assertThrows(IllegalArgumentException.class, () -> PageRequest.of(1, 101));
        assertThrows(IllegalArgumentException.class,
                () -> PageRequest.withMaxPageSize(Long.MAX_VALUE, 100, true, 100).offset());
        assertEquals(2000, PageRequest.withMaxPageSize(1, 2000, false, 2000).pageSize());
    }

    @Test
    void legacyPageValidatesSortOffsetAndLimitBeforeQuery() {
        insertSeries(2);
        assertThrows(IllegalArgumentException.class, () -> mapper.selectPage(c -> { }, null, false, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> mapper.selectPage(c -> { }, idColumn(), false, -1, 1));
        assertThrows(IllegalArgumentException.class, () -> mapper.selectPage(c -> { }, idColumn(), false, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> mapper.selectPage(c -> { }, idColumn(), false, 0, PageRequest.DEFAULT_MAX_PAGE_SIZE + 1));

        List<PureEntity> records = mapper.selectPage(c -> { }, idColumn(), false, 0, 1);
        assertEquals(List.of(1L), records.stream().map(item -> item.id).toList());
    }

    @Test
    void cursorBatchProcessing_usesIdCursorAndTotalRowLimit() {
        insertSeries(5);
        List<Long> visited = new ArrayList<>();
        List<Integer> batchSizes = new ArrayList<>();
        long processed = mapper.processBatches(tenantSpec("T1"), BatchQueryRequest.of(2, 4), batch -> {
            batchSizes.add(batch.size());
            batch.forEach(item -> visited.add(item.id));
        });
        assertEquals(4, processed);
        assertEquals(List.of(2, 2), batchSizes);
        assertEquals(List.of(1L, 2L, 3L, 5L), visited, "T2记录不得混入T1游标导出");

        List<PureEntity> afterTwo = mapper.selectBatch(tenantSpec("T1"), BatchQueryRequest.of(2, 10), 2L);
        assertEquals(List.of(3L, 5L), afterTwo.stream().map(item -> item.id).toList());
        assertEquals(2000, BatchQueryRequest.of(2000, 10000).batchSize());
        assertThrows(IllegalArgumentException.class, () -> BatchQueryRequest.of(2001, 10000));
        assertThrows(IllegalArgumentException.class, () -> BatchQueryRequest.of(100, 0));

        List<Long> visitedAfterMutation = new ArrayList<>();
        mapper.processBatches(tenantSpec("T1"), BatchQueryRequest.of(2, 4), batch -> {
            batch.forEach(item -> visitedAfterMutation.add(item.id));
            batch.get(batch.size() - 1).id = 999L;
        });
        assertEquals(List.of(1L, 2L, 3L, 5L), visitedAfterMutation, "业务回调修改实体主键不得影响内部游标");
    }

    @Test
    void dtoConversion_usesSpiWithoutCouplingCoreToMapperFramework() {
        insertSeries(2);
        SqlColumn<String> tenant = tenantColumn();
        List<PureDto> result = mapper.selectAsList(PureDto.class, c -> c.and(tenant, isEqualTo("T1")));
        assertEquals(2, result.size());
        assertEquals("名称1", result.get(0).name);
        PureDto one = mapper.selectByIdAs(1L, PureDto.class).orElseThrow();
        assertEquals(1L, one.id);
    }

    @Test
    @SuppressWarnings("unchecked")
    void selectProjection_aggregatesInDatabaseWithGlobalFilters() {
        insertSeries(5);
        SqlColumn<BigDecimal> amount = (SqlColumn<BigDecimal>) mapper.metadata().column("amount").column();
        BasicColumn[] projection = {
                count().as("totalrecord"),
                sum(amount).as("totalamount")
        };

        List<Map<String, Object>> rows = mapper.selectProjection(projection,
                c -> c.and(tenantColumn(), isEqualTo("T1")));
        assertEquals(1, rows.size());
        assertEquals(4L, ((Number) rows.get(0).get("totalrecord")).longValue());
        assertEquals(0, new BigDecimal("40.00").compareTo((BigDecimal) rows.get(0).get("totalamount")));

        List<Map<String, Object>> empty = mapper.selectProjection(projection,
                c -> c.and(tenantColumn(), isEqualTo("NONE")));
        assertEquals(0L, ((Number) empty.get(0).get("totalrecord")).longValue());
        assertNull(empty.get(0).get("totalamount"));

        assertThrows(NullPointerException.class, () -> mapper.selectProjection(null, null));
        assertThrows(IllegalArgumentException.class, () -> mapper.selectProjection(new BasicColumn[0], null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void selectProjection_pureSumWithoutMatchingRowsReturnsEmptyList() {
        insertSeries(5);
        SqlColumn<BigDecimal> amount = (SqlColumn<BigDecimal>) mapper.metadata().column("amount").column();
        BasicColumn[] pureSum = { sum(amount).as("totalamount") };

        List<Map<String, Object>> rows = mapper.selectProjection(pureSum,
                c -> c.and(tenantColumn(), isEqualTo("T1")));
        assertEquals(1, rows.size());
        assertEquals(0, new BigDecimal("40.00").compareTo((BigDecimal) rows.get(0).get("totalamount")));

        List<Map<String, Object>> empty = mapper.selectProjection(pureSum,
                c -> c.and(tenantColumn(), isEqualTo("NONE")));
        assertNotNull(empty);
        assertTrue(empty.isEmpty(), "纯 SUM 无匹配行返回全 NULL 行时不得产生 [null] 或触发 NPE");
    }

    private void insertSeries(int count) {
        List<PureEntity> entities = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            PureEntity entity = entity(i, i == 4 ? "T2" : "T1", "名称" + i);
            entity.note = "N" + i;
            entities.add(entity);
        }
        assertEquals(count, mapper.insertBatch(entities));
    }

    private QuerySpec tenantSpec(String tenant) {
        return QuerySpec.empty().and(tenantColumn(), isEqualTo(tenant));
    }

    private SqlColumn<String> tenantColumn() {
        return (SqlColumn<String>) mapper.metadata().column("tenant").column();
    }

    private SqlColumn<Long> idColumn() {
        return (SqlColumn<Long>) mapper.metadata().column("id").column();
    }
}
