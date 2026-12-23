package cn.kunter.mybatis.pure.spring.autoconfigure.fixture.auto;

import cn.kunter.mybatis.pure.annotation.Table;
import cn.kunter.mybatis.pure.annotation.TableId;

/** Mapper 自动扫描测试实体。 */
@Table("pure_auto_scan_entity")
public class PureScanEntity {

    @TableId
    public Long id;

    public String name;
}
