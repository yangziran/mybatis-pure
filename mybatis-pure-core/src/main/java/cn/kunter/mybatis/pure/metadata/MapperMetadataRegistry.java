package cn.kunter.mybatis.pure.metadata;

import cn.kunter.mybatis.pure.core.BaseMapperPure;
import cn.kunter.mybatis.pure.exception.MyBatisPureException;
import cn.kunter.mybatis.pure.util.GenericUtils;

import java.lang.reflect.Type;

/**
 * 负责从 MyBatis Mapper 代理对象上自动提取对应 Entity 的元数据缓存
 */
public final class MapperMetadataRegistry {

    private static final ClassValue<EntityMetadata> CACHE = new ClassValue<>() {
        @Override
        protected EntityMetadata computeValue(Class<?> mapperInterface) {
            return resolveMetadata(mapperInterface);
        }
    };

    private MapperMetadataRegistry() {
    }

    /**
     * 获取 Mapper 对应的实体元数据
     * @param mapperProxy Mapper 实例
     * @return 对应的实体元数据
     */
    public static EntityMetadata get(Object mapperProxy) {
        Class<?>[] interfaces = mapperProxy.getClass().getInterfaces();
        for (Class<?> mapperInterface : interfaces) {
            if (BaseMapperPure.class.isAssignableFrom(mapperInterface)) {
                return CACHE.get(mapperInterface);
            }
        }
        throw new IllegalArgumentException("Cannot resolve EntityMetadata for proxy: " + mapperProxy.getClass());
    }

    private static EntityMetadata resolveMetadata(Class<?> mapperInterface) {
        Type[] types = GenericUtils.resolveTypeArguments(mapperInterface, BaseMapperPure.class);
        if (types != null && types.length > 0 && types[0] instanceof Class<?> entityClass) {
            return MetadataCache.get(entityClass);
        }
        throw new MyBatisPureException("无法从 Mapper 接口解析实体泛型: " + mapperInterface.getName());
    }

}
