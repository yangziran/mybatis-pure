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
     * @param clazz Bean 的类型
     * @param <T> Bean 类型泛型
     * @return 有序 Bean 列表，如果上下文不可用则返回空列表
     */
    public static <T> List<T> getBeans(Class<T> clazz) {
        ConfigurableApplicationContext context = applicationContext;
        if (context == null) {
            return Collections.emptyList();
        }
        try {
            return context.getBeanProvider(clazz).orderedStream().toList();
        } catch (Exception e) {
            return Collections.emptyList();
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
