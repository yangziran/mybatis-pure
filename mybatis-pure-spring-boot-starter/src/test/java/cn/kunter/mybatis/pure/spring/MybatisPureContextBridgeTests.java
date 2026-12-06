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
