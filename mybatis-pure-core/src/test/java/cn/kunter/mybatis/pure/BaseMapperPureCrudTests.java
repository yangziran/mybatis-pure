package cn.kunter.mybatis.pure;

import cn.kunter.mybatis.pure.exception.MyBatisPureException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Pure 单条、批量、逻辑删除与两类锁行为测试。 */
class BaseMapperPureCrudTests extends PureTestSupport {

    @Test
    void crudVersionAndDatabaseDefault_workTogether() throws Exception {
        PureEntity entity = entity(1L, "T1", "初始");
        assertEquals(1, mapper.insert(entity));
        assertEquals("DB_DEFAULT", noteOf(1L), "单条选择性插入必须保留数据库默认值");

        PureEntity stored = mapper.selectById(1L).orElseThrow();
        assertEquals("初始", stored.name);
        assertEquals(0, stored.version);
        assertEquals("T1", stored.tenant, "下划线列通过Pure别名映射");

        stored.name = "版本更新";
        assertEquals(1, mapper.updateByIdWithVersion(stored));
        PureEntity updated = mapper.selectById(1L).orElseThrow();
        assertEquals("版本更新", updated.name);
        assertEquals(1, updated.version);
        assertEquals(0, stored.version, "框架不隐式修改调用方对象，旧对象再次更新仍须失败");
        assertEquals(0, mapper.updateByIdWithVersion(stored));
        assertEquals("DB_DEFAULT", noteOf(1L), "选择性版本更新不得把null字段写空");

        assertThrows(MyBatisPureException.class, () -> mapper.updateById(stored));
        assertThrows(MyBatisPureException.class, () -> mapper.updateByIdAll(stored));
        assertEquals(1, mapper.deleteById(1L));
        assertTrue(mapper.selectById(1L).isEmpty(), "逻辑删除后默认查询不可见");
        assertEquals(1, countAll(), "逻辑删除不应物理删除记录");
    }

    @Test
    void selectByIdForUpdate_andOrdinaryUpdate_haveDistinctSemantics() {
        mapper.insert(entity(1L, "T1", "锁查询"));
        PureEntity locked = mapper.selectByIdForUpdate(1L).orElseThrow();
        assertEquals("锁查询", locked.name);
        assertTrue(mapper.selectByIdForUpdate(99L).isEmpty());
        assertThrows(NullPointerException.class, () -> mapper.selectByIdForUpdate(null));

        PureNoVersionEntityMapper ordinary = sqlSession.getMapper(PureNoVersionEntityMapper.class);
        PureNoVersionEntity update = new PureNoVersionEntity();
        update.id = 1L;
        update.name = "普通更新";
        update.status = 1;
        assertEquals(1, ordinary.updateById(update));
        assertEquals(1, ordinary.updateByIdAll(update));
        assertEquals("普通更新", mapper.selectById(1L).orElseThrow().name);
    }

    @Test
    void updateByIdAllWithVersion_clearsNullableColumnsAndRejectsStaleVersion() throws Exception {
        PureEntity entity = entity(1L, "T1", "全字段更新");
        entity.note = "CUSTOM";
        mapper.insert(entity);

        PureEntity update = entity(1L, "T1", "显式清空");
        update.note = null;
        assertEquals(1, mapper.updateByIdAllWithVersion(update));
        assertNull(noteOf(1L));
        assertEquals(1, mapper.selectById(1L).orElseThrow().version);
        assertEquals(0, mapper.updateByIdAllWithVersion(update));
        assertNull(noteOf(1L), "旧版本冲突不得再次写入");
    }

    @Test
    void insertBatchSelective_groupsByNonNullColumnsAndKeepsDefault() throws Exception {
        PureEntity defaults = entity(1L, "T1", "默认");
        PureEntity custom = entity(2L, "T1", "自定义");
        custom.note = "CUSTOM";
        assertEquals(2, mapper.insertBatchSelective(List.of(defaults, custom), 1));
        assertEquals("DB_DEFAULT", noteOf(1L));
        assertEquals("CUSTOM", noteOf(2L));
        assertEquals(0, mapper.insertBatchSelective(List.of()));
        assertThrows(IllegalArgumentException.class, () -> mapper.insertBatchSelective(List.of(entity(3L, "T1", "超批")), 2001));
        assertThrows(MyBatisPureException.class, () -> mapper.insertBatchSelective(java.util.Arrays.asList(defaults, null)));
    }
}
