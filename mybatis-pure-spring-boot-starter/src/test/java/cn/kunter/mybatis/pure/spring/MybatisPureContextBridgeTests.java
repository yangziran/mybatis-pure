package cn.kunter.mybatis.pure.spring;

import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.metadata.RuntimeSqlTable;
import cn.kunter.mybatis.pure.spi.AuditFillHandler;
import cn.kunter.mybatis.pure.spi.DataFilterHandler;
import cn.kunter.mybatis.pure.spi.DtoMapperHandler;
import cn.kunter.mybatis.pure.spring.autoconfigure.MybatisPureContextBridge;
import cn.kunter.mybatis.pure.spring.spi.SpringAuditFillHandler;
import cn.kunter.mybatis.pure.spring.spi.SpringDataFilterHandler;
import cn.kunter.mybatis.pure.spring.spi.SpringDtoMapperHandler;
import org.junit.jupiter.api.Test;
import org.mybatis.dynamic.sql.AndOrCriteriaGroup;
import org.mybatis.dynamic.sql.SqlBuilder;
import org.mybatis.dynamic.sql.SqlColumn;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.annotation.Order;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Spring 上下文桥接与三类 SPI 委托测试。 */
class MybatisPureContextBridgeTests {

    @SuppressWarnings("unchecked")
    private static AndOrCriteriaGroup criterion(String column) {
        return SqlBuilder.and((SqlColumn<Object>) new RuntimeSqlTable("t_filter").column(column),
                SqlBuilder.isEqualTo((Object) 1));
    }

    @Test
    void springBridge_resolvesBeanAndDelegatesSpiCalls() {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.registerBean(TestHandler.class);
        context.refresh();
        new MybatisPureContextBridge().initialize(context);

        assertSame(context, MybatisPureContextBridge.getApplicationContext());
        assertNotNull(MybatisPureContextBridge.getBean(TestHandler.class));
        TestHandler handler = context.getBean(TestHandler.class);

        SpringAuditFillHandler audit = new SpringAuditFillHandler();
        audit.fillInsert("entity", null);
        audit.fillUpdate("entity", null);
        assertEquals(List.of("insert", "update"), handler.auditCalls);

        assertTrue(new SpringDataFilterHandler().getGlobalFilters(null).isEmpty());
        assertEquals(1, handler.filterCalls);

        SpringDtoMapperHandler dto = new SpringDtoMapperHandler();
        assertEquals("source-spring", dto.convert("source", String.class));
        assertEquals(List.of("source-spring"), dto.convertList(List.of("source"), String.class));

        context.close();
        assertNull(MybatisPureContextBridge.getBean(TestHandler.class), "容器异常时getBean按现有契约返回null");
    }

    @Test
    void springBridge_delegatesAllAuditHandlersInOrderAndSkipsItself() {
        List<String> calls = new ArrayList<>();
        SpringAuditFillHandler audit = new SpringAuditFillHandler();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(FirstAuditHandler.class, () -> new FirstAuditHandler(calls));
            context.registerBean(SecondAuditHandler.class, () -> new SecondAuditHandler(calls));
            context.registerBean(SpringAuditFillHandler.class, () -> audit);
            context.refresh();
            new MybatisPureContextBridge().initialize(context);

            audit.fillInsert("entity", null);
            audit.fillUpdate("entity", null);

            assertEquals(List.of("first-insert", "second-insert", "first-update", "second-update"), calls);
        }
    }

    @Test
    void springBridge_restoresCompletedHandlersWhenLaterHandlerFails() {
        List<String> calls = new ArrayList<>();
        SpringAuditFillHandler audit = new SpringAuditFillHandler();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(FirstAuditHandler.class, () -> new FirstAuditHandler(calls));
            context.registerBean(FailingAuditHandler.class, () -> new FailingAuditHandler(calls));
            context.registerBean(SpringAuditFillHandler.class, () -> audit);
            context.refresh();
            new MybatisPureContextBridge().initialize(context);

            assertThrows(IllegalStateException.class, () -> audit.fillInsert("entity", null));
            assertThrows(IllegalStateException.class, () -> audit.fillUpdate("entity", null));
            assertEquals(List.of("first-insert", "failing-insert", "first-after",
                    "first-update", "failing-update", "first-after"), calls);
        }
    }

    @Test
    void springBridge_mergesAllDataFilterHandlersInOrderAndSkipsItself() {
        List<String> calls = new ArrayList<>();
        SpringDataFilterHandler filter = new SpringDataFilterHandler();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(FirstFilterHandler.class, () -> new FirstFilterHandler(calls));
            context.registerBean(SecondFilterHandler.class, () -> new SecondFilterHandler(calls));
            context.registerBean(SpringDataFilterHandler.class, () -> filter);
            context.refresh();
            new MybatisPureContextBridge().initialize(context);

            List<AndOrCriteriaGroup> filters = filter.getGlobalFilters(null);

            assertEquals(List.of("first", "second"), calls);
            assertEquals(2, filters.size(), "多个数据过滤处理器的条件必须全部合并，禁止静默丢弃");
        }
    }

    @Test
    void springBridge_dataFilterFailurePropagatesInsteadOfSilentEmpty() {
        SpringDataFilterHandler filter = new SpringDataFilterHandler();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(FailingFilterHandler.class);
            context.registerBean(SpringDataFilterHandler.class, () -> filter);
            context.refresh();
            new MybatisPureContextBridge().initialize(context);

            IllegalStateException ex = assertThrows(IllegalStateException.class, () -> filter.getGlobalFilters(null));
            assertEquals("filter-boom", ex.getMessage(), "数据过滤处理器异常必须向上抛出，禁止降级为无过滤查询");
        }
    }

    @Test
    void springBridge_getBeansFailsFastWhenContextBroken() {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.registerBean(TestHandler.class);
        context.refresh();
        new MybatisPureContextBridge().initialize(context);
        context.close();

        assertNull(MybatisPureContextBridge.getApplicationContext(), "上下文关闭后桥接引用必须释放");
        assertThrows(IllegalStateException.class, () -> MybatisPureContextBridge.getBeans(DataFilterHandler.class),
                "Spring上下文已关闭时解析Bean必须快速失败，禁止静默返回空集合");
    }

    @Test
    void springBridge_rejectsSecondActiveContext() {
        try (AnnotationConfigApplicationContext first = new AnnotationConfigApplicationContext();
             AnnotationConfigApplicationContext second = new AnnotationConfigApplicationContext()) {
            first.refresh();
            second.refresh();
            new MybatisPureContextBridge().initialize(first);
            assertThrows(IllegalStateException.class, () -> new MybatisPureContextBridge().initialize(second));
            assertSame(first, MybatisPureContextBridge.getApplicationContext());
        }
    }

    @Test
    void springBridge_clearsReferenceWhenContextClosed() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(TestHandler.class);
            context.refresh();
            new MybatisPureContextBridge().initialize(context);
            assertSame(context, MybatisPureContextBridge.getApplicationContext());
        }
        assertNull(MybatisPureContextBridge.getApplicationContext(), "容器关闭事件必须触发桥接引用释放");
    }

    @Test
    void springBridge_replacesClosedContextWhenRebuilt() {
        TestHandler oldHandler;
        try (AnnotationConfigApplicationContext oldContext = new AnnotationConfigApplicationContext()) {
            oldContext.registerBean(TestHandler.class);
            oldContext.refresh();
            new MybatisPureContextBridge().initialize(oldContext);
            oldHandler = oldContext.getBean(TestHandler.class);
        }

        try (AnnotationConfigApplicationContext newContext = new AnnotationConfigApplicationContext()) {
            newContext.registerBean(TestHandler.class);
            newContext.refresh();
            new MybatisPureContextBridge().initialize(newContext);

            assertSame(newContext, MybatisPureContextBridge.getApplicationContext());
            assertNotSame(oldHandler, MybatisPureContextBridge.getBean(TestHandler.class));
            assertSame(newContext.getBean(TestHandler.class), MybatisPureContextBridge.getBean(TestHandler.class));
        }
    }

    @Order(1)
    static class FirstFilterHandler implements DataFilterHandler {

        private final List<String> calls;

        FirstFilterHandler(List<String> calls) {
            this.calls = calls;
        }

        @Override
        public List<AndOrCriteriaGroup> getGlobalFilters(EntityMetadata metadata) {
            calls.add("first");
            return List.of(criterion("c1"));
        }
    }

    @Order(2)
    static class SecondFilterHandler implements DataFilterHandler {

        private final List<String> calls;

        SecondFilterHandler(List<String> calls) {
            this.calls = calls;
        }

        @Override
        public List<AndOrCriteriaGroup> getGlobalFilters(EntityMetadata metadata) {
            calls.add("second");
            return List.of(criterion("c2"));
        }
    }

    static class FailingFilterHandler implements DataFilterHandler {

        @Override
        public List<AndOrCriteriaGroup> getGlobalFilters(EntityMetadata metadata) {
            throw new IllegalStateException("filter-boom");
        }
    }

    @Order(1)
    static class FirstAuditHandler extends RecordingAuditHandler {

        FirstAuditHandler(List<String> calls) {
            super("first", calls);
        }
    }

    @Order(2)
    static class SecondAuditHandler extends RecordingAuditHandler {

        SecondAuditHandler(List<String> calls) {
            super("second", calls);
        }
    }

    @Order(2)
    static class FailingAuditHandler extends RecordingAuditHandler {

        FailingAuditHandler(List<String> calls) {
            super("failing", calls);
        }

        @Override
        public void fillInsert(Object entity, EntityMetadata metadata) {
            super.fillInsert(entity, metadata);
            throw new IllegalStateException("插入填充失败");
        }

        @Override
        public void fillUpdate(Object entity, EntityMetadata metadata) {
            super.fillUpdate(entity, metadata);
            throw new IllegalStateException("更新填充失败");
        }
    }

    abstract static class RecordingAuditHandler implements AuditFillHandler {

        private final String name;
        private final List<String> calls;

        RecordingAuditHandler(String name, List<String> calls) {
            this.name = name;
            this.calls = calls;
        }

        @Override
        public void fillInsert(Object entity, EntityMetadata metadata) {
            calls.add(name + "-insert");
        }

        @Override
        public void fillUpdate(Object entity, EntityMetadata metadata) {
            calls.add(name + "-update");
        }

        @Override
        public void afterWrite(Object entity, EntityMetadata metadata) {
            calls.add(name + "-after");
        }
    }

    /** 同时实现三类 SPI 的测试 Bean。 */
    static class TestHandler implements AuditFillHandler, DataFilterHandler, DtoMapperHandler {

        private final List<String> auditCalls = new ArrayList<>();
        private int filterCalls;

        @Override
        public void fillInsert(Object entity, EntityMetadata metadata) {
            auditCalls.add("insert");
        }

        @Override
        public void fillUpdate(Object entity, EntityMetadata metadata) {
            auditCalls.add("update");
        }

        @Override
        public List<AndOrCriteriaGroup> getGlobalFilters(EntityMetadata metadata) {
            filterCalls++;
            return List.of();
        }

        @Override
        public <T, D> D convert(T source, Class<D> targetClass) {
            return targetClass.cast(source + "-spring");
        }

        @Override
        public <T, D> List<D> convertList(List<T> sourceList, Class<D> targetClass) {
            return sourceList.stream().map(item -> convert(item, targetClass)).toList();
        }
    }
}
