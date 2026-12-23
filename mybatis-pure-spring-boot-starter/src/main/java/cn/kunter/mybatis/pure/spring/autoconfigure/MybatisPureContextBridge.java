package cn.kunter.mybatis.pure.spring.autoconfigure;

import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;

import java.util.Collections;
import java.util.List;

/**
 * Spring 上下文持有者，用于非 Spring 托管的类获取 Bean
 */
public class MybatisPureContextBridge implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static volatile ConfigurableApplicationContext applicationContext;

    /** 本 JVM 是否曾绑定过 Spring 上下文：区分纯 MyBatis 环境与已关闭的 Spring 环境 */
    private static volatile boolean contextBound;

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
     * 从未绑定 Spring 上下文（纯 MyBatis 环境）或容器中确实没有该类型 Bean 时返回空列表；
     * 上下文已关闭或 Bean 解析失败（创建异常）时抛出异常，
     * 避免数据过滤、审计等安全相关链路静默降级为空实现
     * @param clazz Bean 的类型
     * @param <T> Bean 类型泛型
     * @return 有序 Bean 列表
     */
    public static <T> List<T> getBeans(Class<T> clazz) {
        ConfigurableApplicationContext context = applicationContext;
        if (context == null) {
            if (contextBound) {
                throw new IllegalStateException("Spring 上下文已关闭，拒绝静默降级返回空 " + clazz.getName());
            }
            return Collections.emptyList();
        }
        if (!context.isActive()) {
            throw new IllegalStateException("Spring 上下文已关闭，拒绝静默降级返回空 " + clazz.getName());
        }
        try {
            return context.getBeanProvider(clazz).orderedStream().toList();
        } catch (Exception e) {
            throw new IllegalStateException("从 Spring 容器解析 " + clazz.getName() + " 失败，拒绝静默降级", e);
        }
    }

    /**
     * 初始化 Spring 上下文，已关闭的旧上下文允许被新上下文替换；
     * 上下文关闭时释放桥接引用（保留安全 fail-closed 标记），避免悬空持有已关闭容器
     * @param applicationContext 可配置的应用上下文
     */
    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        synchronized (MybatisPureContextBridge.class) {
            ConfigurableApplicationContext current = MybatisPureContextBridge.applicationContext;
            if (current == applicationContext) {
                return;
            }
            if (current != null && current.isActive()) {
                throw new IllegalStateException("MyBatis-Pure 不支持同时桥接多个存活 Spring 上下文，请先关闭旧上下文");
            }
            MybatisPureContextBridge.applicationContext = applicationContext;
            contextBound = true;
            applicationContext.addApplicationListener(event -> {
                if (event instanceof ContextClosedEvent closedEvent) {
                    synchronized (MybatisPureContextBridge.class) {
                        if (MybatisPureContextBridge.applicationContext == closedEvent.getApplicationContext()) {
                            MybatisPureContextBridge.applicationContext = null;
                        }
                    }
                }
            });
        }
    }

}
