package cn.kunter.mybatis.pure;

import cn.kunter.mybatis.pure.annotation.Table;
import cn.kunter.mybatis.pure.annotation.TableField;
import cn.kunter.mybatis.pure.annotation.TableId;
import cn.kunter.mybatis.pure.annotation.Version;
import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.core.BaseMapperPure;
import cn.kunter.mybatis.pure.lambda.LambdaSqlHelper;
import cn.kunter.mybatis.pure.metadata.MetadataCache;
import cn.kunter.mybatis.pure.util.GenericUtils;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Type;

import static org.junit.jupiter.api.Assertions.*;

/** Pure 继承元数据、字段排除和版本识别测试。 */
class MetadataCacheTests {

    @Test
    void inheritedMetadata_includesParentIdVersionAndSkipsNonColumn() {
        EntityMetadata metadata = MetadataCache.get(ChildEntity.class);
        assertEquals("child_table", metadata.table().tableName());
        assertEquals("ID", metadata.idColumn().orElseThrow().columnName().toUpperCase());
        assertTrue(metadata.versionColumn().isPresent());
        assertEquals("SUBJECT_CODE", metadata.column("subjectCode").columnName().toUpperCase());
        assertFalse(metadata.hasColumn("nonColumn"));
        assertTrue(metadata.hasColumn("createdBy"));
    }

    @Test
    void genericMapper_resolvesEntityThroughMultiArgumentIntermediateInterfaces() {
        Type[] types = GenericUtils.resolveTypeArguments(IndirectMapper.class, BaseMapperPure.class);
        assertArrayEquals(new Type[]{ChildEntity.class}, types);
    }

    @Test
    void genericParentField_resolvesConcreteJavaType() {
        EntityMetadata metadata = MetadataCache.get(GenericChildEntity.class);
        assertEquals(Long.class, metadata.idColumn().orElseThrow().javaType());
    }

    @Test
    void lambdaProperty_supportsJavaBeansAcronymNaming() {
        assertEquals("u_r_l", LambdaSqlHelper.col(LambdaEntity::getURL).name());
    }

    @Table("lambda_entity")
    static class LambdaEntity {
        private String URL;

        public String getURL() {
            return URL;
        }
    }

    static class GenericParentEntity<I> {
        @TableId private I id;
    }

    @Table("generic_child")
    static class GenericChildEntity extends GenericParentEntity<Long> {
    }

    interface TwoArgumentMapper<A, E> extends BaseMapperPure<E> {
    }

    interface SwappedMapper<E, A> extends TwoArgumentMapper<A, E> {
    }

    interface IndirectMapper extends SwappedMapper<ChildEntity, String> {
    }

    static abstract class ParentEntity {
        @TableId private Long id;
        @Version private Integer version;
        private String createdBy;
        @TableField(exist = false) private String nonColumn;
    }

    @Table("child_table")
    static class ChildEntity extends ParentEntity {
        private String subjectCode;
    }
}
