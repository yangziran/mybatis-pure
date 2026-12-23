package cn.kunter.mybatis.pure;

import cn.kunter.mybatis.pure.metadata.ColumnMetadata;
import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.query.BatchQueryRequest;
import cn.kunter.mybatis.pure.query.PageRequest;
import cn.kunter.mybatis.pure.query.QuerySpec;
import cn.kunter.mybatis.pure.spi.AuditFillHandler;
import cn.kunter.mybatis.pure.spi.DataFilterHandler;
import cn.kunter.mybatis.pure.spi.SpiManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mybatis.dynamic.sql.SqlBuilder;
import org.mybatis.dynamic.sql.SqlColumn;
import org.mybatis.dynamic.sql.delete.render.DeleteStatementProvider;
import org.mybatis.dynamic.sql.render.RenderingStrategies;
import org.mybatis.dynamic.sql.update.render.UpdateStatementProvider;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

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
        assertEquals(0, mapper.select(c -> {}).size());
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
            assertEquals(1, mapper.update(c -> c.set(name).equalTo("条件更新")
                    .where(tenant, SqlBuilder.isEqualTo("T1"))));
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
    void insertBatch_restoresFilledEntitiesWhenLaterEntityFillFails() throws Exception {
        List<AuditFillHandler> handlers = mutableList("AUDIT_FILL_HANDLERS", AuditFillHandler.class);
        PureEntity first = entity(1L, "T1", "一");
        PureEntity second = entity(2L, "T1", "二");
        first.note = "明文一";
        second.note = "明文二";
        List<Object> restored = new ArrayList<>();
        AuditFillHandler audit = new AuditFillHandler() {
            @Override
            public void fillInsert(Object target, EntityMetadata metadata) {
                PureEntity current = (PureEntity) target;
                if (current.id.equals(2L)) {
                    throw new IllegalStateException("模拟第二条填充失败");
                }
                current.note = "ENC_密文";
            }

            @Override
            public void fillUpdate(Object target, EntityMetadata metadata) {
            }

            @Override
            public void afterWrite(Object target, EntityMetadata metadata) {
                PureEntity current = (PureEntity) target;
                current.note = "明文一";
                restored.add(current);
            }
        };
        handlers.add(audit);
        try {
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> mapper.insertBatch(List.of(first, second)));
            assertEquals("模拟第二条填充失败", failure.getMessage());
            assertEquals("明文一", first.note, "前一条已填充实体必须恢复明文");
            assertEquals("明文二", second.note, "填充失败实体不应残留中间状态");
            assertEquals(List.of(first), restored, "afterWrite 必须且只能覆盖已成功填充的实体");
            assertEquals(0, countAll());
        } finally {
            handlers.remove(audit);
        }
    }

    @Test
    void orConditions_cannotBypassLogicDeleteAndTenantFilters() throws Exception {
        List<DataFilterHandler> handlers = mutableList("DATA_FILTER_HANDLERS", DataFilterHandler.class);
        DataFilterHandler tenantFilter = metadata -> {
            SqlColumn<Object> tenant = (SqlColumn<Object>) metadata.column("tenant").column();
            return List.of(SqlBuilder.and(tenant, SqlBuilder.isEqualTo("T1")));
        };
        handlers.add(tenantFilter);
        try {
            mapper.insertBatch(List.of(entity(1L, "T1", "可见"), entity(2L, "T1", "已删除"),
                    entity(3L, "T2", "其他租户")));
            mapper.deleteById(2L);
            SqlColumn<Object> id = (SqlColumn<Object>) mapper.metadata().column("id").column();
            SqlColumn<Object> name = (SqlColumn<Object>) mapper.metadata().column("name").column();

            assertTrue(mapper.select(c -> c.or(id, SqlBuilder.isEqualTo(2L))).isEmpty());
            assertTrue(mapper.select(c -> c.or(id, SqlBuilder.isEqualTo(3L))).isEmpty());
            assertEquals(0, mapper.count(c -> c.or(id, SqlBuilder.isEqualTo(3L))));

            assertEquals(1, mapper.update(c -> c.set(name).equalTo("合法更新")
                    .where(id, SqlBuilder.isEqualTo(1L)).or(id, SqlBuilder.isEqualTo(3L))));
            assertEquals("其他租户", mapper.select(c -> c.or(id, SqlBuilder.isEqualTo(3L))).isEmpty()
                    ? directNameOf(3L) : "过滤失效");
            assertEquals(1, mapper.delete(SqlBuilder.where(id, SqlBuilder.isEqualTo(1L))
                    .or(id, SqlBuilder.isEqualTo(3L)).toWhereApplier()));
            assertEquals("其他租户", directNameOf(3L));
            assertEquals(0, directDeletedOf(2L));
        } finally {
            handlers.remove(tenantFilter);
        }
    }

    @Test
    void delete_rejectsConditionsThatDoNotRender() throws Exception {
        mapper.insertBatch(List.of(entity(1L, "T1", "一"), entity(2L, "T1", "二")));
        SqlColumn<Object> id = (SqlColumn<Object>) mapper.metadata().column("id").column();

        assertThrows(IllegalStateException.class,
                () -> mapper.delete(SqlBuilder.where(id, SqlBuilder.isEqualToWhenPresent((Object) null)).toWhereApplier()));
        assertEquals(2, countAll());
        assertEquals(2, mapper.select(c -> {}).size());
    }

    @Test
    void auditSpi_restoresSuccessfulHandlersWhenLaterHandlerFails() throws Exception {
        List<AuditFillHandler> handlers = mutableList("AUDIT_FILL_HANDLERS", AuditFillHandler.class);
        PureEntity target = entity(1L, "T1", "明文");
        List<String> callbacks = new ArrayList<>();
        AuditFillHandler first = new AuditFillHandler() {
            @Override
            public void fillInsert(Object entity, EntityMetadata metadata) {
                ((PureEntity) entity).name = "密文";
            }

            @Override
            public void fillUpdate(Object entity, EntityMetadata metadata) {
            }

            @Override
            public void afterWrite(Object entity, EntityMetadata metadata) {
                ((PureEntity) entity).name = "明文";
                callbacks.add("first");
            }
        };
        AuditFillHandler failing = new AuditFillHandler() {
            @Override
            public void fillInsert(Object entity, EntityMetadata metadata) {
                throw new IllegalStateException("后续处理器失败");
            }

            @Override
            public void fillUpdate(Object entity, EntityMetadata metadata) {
            }
        };
        handlers.add(first);
        handlers.add(failing);
        try {
            assertThrows(IllegalStateException.class, () -> mapper.insert(target));
            assertEquals("明文", target.name);
            assertEquals(List.of("first"), callbacks);
            assertEquals(0, countAll());
        } finally {
            handlers.remove(failing);
            handlers.remove(first);
        }
    }

    @Test
    void providerPrimitives_enforceWhereGuardAgainstDirectBypass() {
        mapper.insertBatch(List.of(entity(1L, "T1", "一")));
        SqlColumn<Object> name = (SqlColumn<Object>) mapper.metadata().column("name").column();

        // 直接调用常规更新原语且不带 WHERE：必须在执行前被阻断，不能依赖上层 default 方法自觉
        UpdateStatementProvider noWhereUpdate = SqlBuilder.update(mapper.table())
                .set(name).equalTo("绕过")
                .build().render(RenderingStrategies.MYBATIS3);
        IllegalStateException updateEx = assertThrows(IllegalStateException.class,
                () -> mapper.__executeUpdate(noWhereUpdate));
        assertTrue(updateEx.getMessage().contains("安全阻断"));

        // 直接调用常规删除原语且不带 WHERE：同样被阻断
        var deleteBuilder = SqlBuilder.deleteFrom(mapper.table());
        deleteBuilder.configureStatement(c -> c.setNonRenderingWhereClauseAllowed(true));
        DeleteStatementProvider noWhereDelete = deleteBuilder.build().render(RenderingStrategies.MYBATIS3);
        IllegalStateException deleteEx = assertThrows(IllegalStateException.class,
                () -> mapper.__executeDelete(noWhereDelete));
        assertTrue(deleteEx.getMessage().contains("安全阻断"));

        // 数据未被绕过原语修改
        assertEquals("一", mapper.selectById(1L).orElseThrow().name);
    }

    @Test
    @SuppressWarnings("unchecked")
    void providerPrimitives_rejectEveryDirectBusinessCall() throws Exception {
        mapper.insert(entity(1L, "T1", "原始"));
        SqlColumn<Object> id = (SqlColumn<Object>) mapper.metadata().column("id").column();
        SqlColumn<Object> name = (SqlColumn<Object>) mapper.metadata().column("name").column();

        var select = SqlBuilder.select(mapper.columns()).from(mapper.table())
                .where(id, SqlBuilder.isEqualTo(1L)).build().render(RenderingStrategies.MYBATIS3);
        var count = SqlBuilder.countFrom(mapper.table())
                .where(id, SqlBuilder.isEqualTo(1L)).build().render(RenderingStrategies.MYBATIS3);
        UpdateStatementProvider update = SqlBuilder.update(mapper.table())
                .set(name).equalTo("绕过")
                .where(id, SqlBuilder.isEqualTo(1L)).build().render(RenderingStrategies.MYBATIS3);
        DeleteStatementProvider delete = SqlBuilder.deleteFrom(mapper.table())
                .where(id, SqlBuilder.isEqualTo(1L)).build().render(RenderingStrategies.MYBATIS3);

        PureEntity inserted = entity(2L, "T1", "直接插入");
        var insertDsl = SqlBuilder.insert(inserted).into(mapper.table());
        for (ColumnMetadata column : mapper.metadata().columns()) {
            insertDsl.map((SqlColumn<Object>) column.column()).toProperty(column.field().getName());
        }
        var insert = insertDsl.build().render(RenderingStrategies.MYBATIS3);
        List<PureEntity> insertedRows = List.of(entity(3L, "T1", "直接批插一"), entity(4L, "T1", "直接批插二"));
        var insertMultipleDsl = SqlBuilder.insertMultiple(insertedRows).into(mapper.table());
        for (ColumnMetadata column : mapper.metadata().columns()) {
            insertMultipleDsl.map((SqlColumn<Object>) column.column()).toProperty(column.field().getName());
        }
        var insertMultiple = insertMultipleDsl.build().render(RenderingStrategies.MYBATIS3);

        assertInternalCallRejected(() -> mapper.__executeInsert(insert));
        assertInternalCallRejected(() -> mapper.__executeInsertMultiple(insertMultiple));
        assertInternalCallRejected(() -> mapper.__executeSelectMany(select));
        assertInternalCallRejected(() -> mapper.__executeSelectOne(select));
        assertInternalCallRejected(() -> mapper.__executeCount(count));
        assertInternalCallRejected(() -> mapper.__executeUpdate(update));
        assertInternalCallRejected(() -> mapper.__executeUpdateInternal(update));
        assertInternalCallRejected(() -> mapper.__executeUpdateAll(update));
        assertInternalCallRejected(() -> mapper.__executeDelete(delete));
        assertInternalCallRejected(() -> mapper.__executeDeleteInternal(delete));
        assertInternalCallRejected(() -> mapper.__executeDeleteAll(delete));

        assertEquals("原始", mapper.selectById(1L).orElseThrow().name);
        assertEquals(1, countAll());
    }

    @Test
    void selectBatch_rejectsNonNumericIdBeforeFirstQueryAndCallback() {
        StringIdEntityMapper stringMapper = sqlSession.getMapper(StringIdEntityMapper.class);
        StringIdEntity row = new StringIdEntity();
        row.id = "S1";
        row.name = "字符串主键";
        assertEquals(1, stringMapper.insert(row));

        AtomicBoolean callbackInvoked = new AtomicBoolean();
        BatchQueryRequest request = BatchQueryRequest.of(10, 100);
        assertThrows(cn.kunter.mybatis.pure.exception.MyBatisPureException.class,
                () -> stringMapper.selectBatch(QuerySpec.empty(), request, null));
        assertThrows(cn.kunter.mybatis.pure.exception.MyBatisPureException.class,
                () -> stringMapper.processBatches(QuerySpec.empty(), request, batch -> callbackInvoked.set(true)));
        assertFalse(callbackInvoked.get(), "主键类型不支持时必须在首次业务回调之前快速失败");
    }

    @Test
    void insertBatch_chunksCollectionsBeyondSingleStatementLimit() throws Exception {
        List<PureEntity> entities = new ArrayList<>();
        for (long i = 1; i <= 2001; i++) {
            entities.add(entity(i, "T1", "批量" + i));
        }

        assertEquals(2001, mapper.insertBatch(entities), "超过单语句上限的批量插入必须自动分批且影响行数完整");
        assertEquals(2001, countAll());
        assertEquals("批量2001", mapper.selectById(2001L).orElseThrow().name);
    }

    @Test
    void duplicateSelectOne_failsInsteadOfPickingArbitraryRow() {
        mapper.insertBatch(List.of(entity(1L, "T1", "一"), entity(2L, "T1", "二")));
        SqlColumn<Object> tenant = (SqlColumn<Object>) mapper.metadata().column("tenant").column();
        assertThrows(Exception.class, () -> mapper.selectOne(c -> c.and(tenant, SqlBuilder.isEqualTo("T1"))));
    }

    private String directNameOf(long id) throws Exception {
        try (var statement = sqlSession.getConnection().prepareStatement("select name from pure_entity where id=?")) {
            statement.setLong(1, id);
            try (var result = statement.executeQuery()) {
                return result.next() ? result.getString(1) : null;
            }
        }
    }

    private int directDeletedOf(long id) throws Exception {
        try (var statement = sqlSession.getConnection().prepareStatement("select deleted from pure_entity where id=?")) {
            statement.setLong(1, id);
            try (var result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : -1;
            }
        }
    }

    private void assertInternalCallRejected(Executable call) {
        Exception failure = assertThrows(Exception.class, call);
        Throwable current = failure;
        while (current != null) {
            if (current.getMessage() != null && current.getMessage().contains("Provider 原语仅限")) {
                return;
            }
            current = current.getCause();
        }
        fail("直接调用必须由内部执行上下文保护阻断", failure);
    }

    @SuppressWarnings("unchecked")
    private <H> List<H> mutableList(String fieldName, Class<H> handlerType) throws Exception {
        Field field = SpiManager.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        return (List<H>) field.get(null);
    }
}
