package cn.kunter.mybatis.pure.spring.autoconfigure;

import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Collections;
import java.util.List;

/**
 * Spring 上下文持有者，用于非 Spring 托管的类获取 Bean
 */
public class MybatisPureContextBridge implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static volatile ConfigurableApplicationContext applicationContext;

    /**
     * 获取当前的 Spring 应用上下文
     * @return 应用上下文
     */
    public static ApplicationContext getApplicationContext() {
        return applicationContext;
    }

    /**
     * 从 Spring 容器中获取指定类型的 Bean
     * @param clazz Bean 的类型
     * @param <T> Bean 类型泛型
     * @return 对应的 Bean 实例，如果未找到或发生异常则返回 null
     */
    public static <T> T getBean(Class<T> clazz) {
        ConfigurableApplicationContext context = applicationContext;
        if (context == null) {
            return null;
        }
        try {
            return context.getBean(clazz);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 按 Spring 排序契约获取指定类型的全部 Bean
     * 上下文不存在（纯 MyBatis 环境）或容器中确实没有该类型 Bean 时返回空列表；
     * 上下文存在但 Bean 解析失败（如已关闭、创建异常）时抛出异常，
     * 避免数据过滤、审计等安全相关链路静默降级为空实现
     * @param clazz Bean 的类型
     * @param <T> Bean 类型泛型
     * @return 有序 Bean 列表
     */
    public static <T> List<T> getBeans(Class<T> clazz) {
        ConfigurableApplicationContext context = applicationContext;
        if (context == null) {
            return Collections.emptyList();
        }
        try {
            return context.getBeanProvider(clazz).orderedStream().toList();
        } catch (Exception e) {
            throw new IllegalStateException("从 Spring 容器解析 " + clazz.getName() + " 失败，拒绝静默降级", e);
        }
    }

    /**
     * 初始化 Spring 上下文，已关闭的旧上下文允许被新上下文替换
     * @param applicationContext 可配置的应用上下文
     */
    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        ConfigurableApplicationContext current = MybatisPureContextBridge.applicationContext;
        if (current == null || !current.isActive()) {
            MybatisPureContextBridge.applicationContext = applicationContext;
        }
    }

}
