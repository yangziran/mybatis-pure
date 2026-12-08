package cn.kunter.mybatis.pure.spring;

import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.spi.AuditFillHandler;
import cn.kunter.mybatis.pure.spi.DataFilterHandler;
import cn.kunter.mybatis.pure.spi.DtoMapperHandler;
import cn.kunter.mybatis.pure.spring.autoconfigure.MybatisPureContextBridge;
import cn.kunter.mybatis.pure.spring.spi.SpringAuditFillHandler;
import cn.kunter.mybatis.pure.spring.spi.SpringDataFilterHandler;
import cn.kunter.mybatis.pure.spring.spi.SpringDtoMapperHandler;
import org.junit.jupiter.api.Test;
import org.mybatis.dynamic.sql.AndOrCriteriaGroup;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.annotation.Order;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Spring 上下文桥接与三类 SPI 委托测试。 */
class MybatisPureContextBridgeTests {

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
