package cn.kunter.mybatis.pure.spring.spi;

import cn.kunter.mybatis.pure.metadata.EntityMetadata;
import cn.kunter.mybatis.pure.spi.DataFilterHandler;
import cn.kunter.mybatis.pure.spring.autoconfigure.MybatisPureContextBridge;
import org.mybatis.dynamic.sql.AndOrCriteriaGroup;

import java.util.ArrayList;
import java.util.List;

/**
 * 基于 Spring 容器的数据过滤处理器实现
 */
public class SpringDataFilterHandler implements DataFilterHandler {

    /**
     * 获取全局过滤条件 按 Spring 排序契约合并容器中全部数据过滤处理器的条件，
     * 仅在容器确实没有任何处理器时返回空集合；处理器执行异常直接向上抛出，禁止静默丢失过滤条件
     * @param metadata 实体元数据
     * @return 过滤条件组列表
     */
    @Override
    public List<AndOrCriteriaGroup> getGlobalFilters(EntityMetadata metadata) {
        List<DataFilterHandler> springBeans = MybatisPureContextBridge.getBeans(DataFilterHandler.class);
        List<AndOrCriteriaGroup> filters = new ArrayList<>();
        for (DataFilterHandler springBean : springBeans) {
            if (springBean == this) {
                continue;
            }
            List<AndOrCriteriaGroup> beanFilters = springBean.getGlobalFilters(metadata);
            if (beanFilters != null) {
                filters.addAll(beanFilters);
            }
        }
        return filters;
    }

}
