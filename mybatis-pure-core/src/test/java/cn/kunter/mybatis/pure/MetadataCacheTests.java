package cn.kunter.mybatis.pure;

import cn.kunter.mybatis.pure.annotation.Table;
import cn.kunter.mybatis.pure.annotation.TableField;
import cn.kunter.mybatis.pure.annotation.TableId;
import cn.kunter.mybatis.pure.annotation.Version;
import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.metadata.MetadataCache;
import org.junit.jupiter.api.Test;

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
