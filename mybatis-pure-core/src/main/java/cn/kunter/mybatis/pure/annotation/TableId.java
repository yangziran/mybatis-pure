package cn.kunter.mybatis.pure.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记实体类的主键字段 用于支撑 updateById, deleteById, selectById 等内置基类方法
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface TableId {

    /**
     * @return 数据库中的列名。如果不指定，将使用属性名转换为下划线格式
     */
    String value() default "";

    /**
     * 是否为自增主键。
     * 语义边界：为 true 时主键值由数据库 AUTO_INCREMENT 生成，插入语句不会显式覆盖 null 主键；
     * 受 MyBatis Provider 机制限制，当前不会将生成的主键回填到实体字段，
     * 如需在插入后获取主键，请显式按唯一业务列回查，或改用应用侧 ID（如雪花 ID）后关闭本标记。
     * @return 是否为自增主键
     */
    boolean autoIncrement() default false;

}
