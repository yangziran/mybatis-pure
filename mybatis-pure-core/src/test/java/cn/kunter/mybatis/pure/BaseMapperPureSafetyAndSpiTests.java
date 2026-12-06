package cn.kunter.mybatis.pure;

import cn.kunter.mybatis.pure.query.PageRequest;
import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.query.QuerySpec;
import cn.kunter.mybatis.pure.spi.DataFilterHandler;
import cn.kunter.mybatis.pure.spi.AuditFillHandler;
import cn.kunter.mybatis.pure.spi.SpiManager;
import org.junit.jupiter.api.Test;
import org.mybatis.dynamic.sql.SqlColumn;
import org.mybatis.dynamic.sql.SqlBuilder;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Pure 全表写保护、逻辑删除、全局数据过滤与审计 SPI 测试。 */
class BaseMapperPureSafetyAndSpiTests extends PureTestSupport {

    @Test
    void unsafeWrites_areRejectedAndExplicitAllApisRemainAvailable() throws Exception {
        mapper.insertBatch(List.of(entity(1L, "T1", "一"), entity(2L, "T1", "二")));
        PureNoVersionEntityMapper ordinary = sqlSession.getMapper(PureNoVersionEntityMapper.class);
        SqlColumn<Object> name = (SqlColumn<Object>) ordinary.metadata().column("name").column();

        assertThrows(IllegalStateException.class, () -> ordinary.update(c -> c.set(name).equalTo("危险")));
        assertThrows(IllegalStateException.class, () -> ordinary.delete(null));
        assertEquals(2, ordinary.updateAll(c -> c.set(name).equalTo("全部")));
        assertEquals(2, ordinary.deleteAll(null));
        assertEquals(0, countAll());
    }

    @Test
    void logicalDelete_requiresConditionButExplicitDeleteAllIsLogical() throws Exception {
        mapper.insertBatch(List.of(entity(1L, "T1", "一"), entity(2L, "T1", "二")));
        assertThrows(IllegalStateException.class, () -> mapper.delete(null));
        assertEquals(2, mapper.deleteAll(null));
        assertEquals(2, countAll());
        assertEquals(0, mapper.select(c -> { }).size());
    }

    @Test
    void globalFilter_appliesToCountSelectPageAndVersionUpdate() throws Exception {
        List<DataFilterHandler> handlers = mutableList("DATA_FILTER_HANDLERS", DataFilterHandler.class);
        DataFilterHandler tenantFilter = metadata -> {
            if (!"pure_entity".equals(metadata.table().tableName())) {
                return List.of();
            }
            SqlColumn<Object> tenant = (SqlColumn<Object>) metadata.column("tenant").column();
            return List.of(SqlBuilder.and(tenant, SqlBuilder.isEqualTo("T1")));
        };
        handlers.add(tenantFilter);
        try {
            PureEntity visible = entity(1L, "T1", "可见");
            PureEntity hidden = entity(2L, "T2", "不可见");
            mapper.insertBatch(List.of(visible, hidden));

            QuerySpec pageSpec = QuerySpec.empty().orderBy((SqlColumn<Long>) mapper.metadata().column("id").column());
            assertEquals(1, mapper.selectPage(pageSpec, PageRequest.of(1, 10)).total());
            assertTrue(mapper.selectById(2L).isEmpty());
            hidden.name = "越权更新";
            assertEquals(0, mapper.updateByIdWithVersion(hidden));
            visible.name = "可见更新";
            assertEquals(1, mapper.updateByIdWithVersion(visible));
            SqlColumn<Object> name = (SqlColumn<Object>) mapper.metadata().column("name").column();
            SqlColumn<Object> tenant = (SqlColumn<Object>) mapper.metadata().column("tenant").column();
            assertThrows(IllegalStateException.class, () -> mapper.update(c -> c.set(name).equalTo("无用户条件")));
            assertEquals(1, mapper.update(c -> c.set(name).equalTo("条件更新").where(tenant, SqlBuilder.isEqualTo("T1"))));
            assertEquals("条件更新", mapper.selectById(1L).orElseThrow().name);
        } finally {
            handlers.remove(tenantFilter);
        }
    }

    @Test
    void auditSpi_fillsInsertAndVersionUpdate() throws Exception {
        List<AuditFillHandler> handlers = mutableList("AUDIT_FILL_HANDLERS", AuditFillHandler.class);
        AuditFillHandler audit = new AuditFillHandler() {
            @Override
            public void fillInsert(Object entity, EntityMetadata metadata) {
                ((PureEntity) entity).note = "AUDIT_INSERT";
            }

            @Override
            public void fillUpdate(Object entity, EntityMetadata metadata) {
                ((PureEntity) entity).name = ((PureEntity) entity).name + "_AUDIT";
            }
        };
        handlers.add(audit);
        try {
            PureEntity entity = entity(1L, "T1", "审计");
            mapper.insert(entity);
            assertEquals("AUDIT_INSERT", noteOf(1L));
            entity.name = "更新";
            assertEquals(1, mapper.updateByIdWithVersion(entity));
            assertEquals("更新_AUDIT", mapper.selectById(1L).orElseThrow().name);
        } finally {
            handlers.remove(audit);
        }
    }

    @Test
    void duplicateSelectOne_failsInsteadOfPickingArbitraryRow() {
        mapper.insertBatch(List.of(entity(1L, "T1", "一"), entity(2L, "T1", "二")));
        SqlColumn<Object> tenant = (SqlColumn<Object>) mapper.metadata().column("tenant").column();
        assertThrows(Exception.class, () -> mapper.selectOne(c -> c.and(tenant, SqlBuilder.isEqualTo("T1"))));
    }

    @SuppressWarnings("unchecked")
    private <H> List<H> mutableList(String fieldName, Class<H> handlerType) throws Exception {
        Field field = SpiManager.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        return (List<H>) field.get(null);
    }
}
