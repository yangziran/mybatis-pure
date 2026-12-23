package cn.kunter.mybatis.pure.spring.autoconfigure;

import cn.kunter.mybatis.pure.core.BaseMapperPure;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.mapper.MapperScannerConfigurer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Optional;

/**
 * MyBatis-Pure Mapper 自动扫描注册器，行为对齐 MyBatis-Spring-Boot 默认扫描器并额外识别 {@link BaseMapperPure}。
 */
class PureMapperScannerRegistrar implements ImportBeanDefinitionRegistrar, BeanFactoryAware, EnvironmentAware {

    private static final Logger logger = LoggerFactory.getLogger(PureMapperScannerRegistrar.class);

    /** Spring BeanFactory，用于读取自动配置包及 SqlSession 组件定义 */
    private BeanFactory beanFactory;

    /** 环境属性，用于读取懒加载与 SqlSession 注入开关 */
    private Environment environment;

    /**
     * 注入 Spring BeanFactory
     */
    @Override
    public void setBeanFactory(BeanFactory beanFactory) throws BeansException {
        this.beanFactory = beanFactory;
    }

    /**
     * 注入 Spring Environment
     */
    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    /**
     * 注册按自动配置包扫描的 MapperScannerConfigurer，同时匹配 BaseMapperPure 子接口与 @Mapper 接口
     */
    @Override
    public void registerBeanDefinitions(AnnotationMetadata importingClassMetadata, BeanDefinitionRegistry registry) {
        if (!AutoConfigurationPackages.has(this.beanFactory)) {
            if (logger.isDebugEnabled()) {
                logger.debug("[MyBatis-Pure] 未确定自动配置包，自动 Mapper 扫描已跳过");
            }
            return;
        }
        List<String> packages = AutoConfigurationPackages.get(this.beanFactory);
        if (logger.isDebugEnabled()) {
            logger.debug("[MyBatis-Pure] 自动扫描 Mapper 基础包: {}", StringUtils.collectionToCommaDelimitedString(packages));
        }

        BeanDefinitionBuilder builder = BeanDefinitionBuilder.genericBeanDefinition(MapperScannerConfigurer.class);
        builder.addPropertyValue("processPropertyPlaceHolders", true);
        builder.addPropertyValue("annotationClass", Mapper.class);
        builder.addPropertyValue("markerInterface", BaseMapperPure.class);
        builder.addPropertyValue("basePackage", StringUtils.collectionToCommaDelimitedString(packages));
        // 与 MyBatis 官方及 MyBatis-Plus 默认扫描器属性对齐，接管二者扫描时保持既有配置行为不回归
        builder.addPropertyValue("lazyInitialization", "${mybatis-plus.lazy-initialization:${mybatis.lazy-initialization:false}}");
        builder.addPropertyValue("defaultScope", "${mybatis-plus.mapper-default-scope:${mybatis.mapper-default-scope:}}");

        Boolean injectSqlSession = environment.getProperty("mybatis.inject-sql-session-on-mapper-scan",
                Boolean.class, true);
        if (injectSqlSession && this.beanFactory instanceof ListableBeanFactory listableBeanFactory) {
            Optional<String> sqlSessionTemplateBeanName = getBeanNameForType(SqlSessionTemplate.class, listableBeanFactory);
            Optional<String> sqlSessionFactoryBeanName = getBeanNameForType(SqlSessionFactory.class, listableBeanFactory);
            if (sqlSessionTemplateBeanName.isPresent() || !sqlSessionFactoryBeanName.isPresent()) {
                builder.addPropertyValue("sqlSessionTemplateBeanName", sqlSessionTemplateBeanName.orElse("sqlSessionTemplate"));
            } else {
                builder.addPropertyValue("sqlSessionFactoryBeanName", sqlSessionFactoryBeanName.get());
            }
        }
        builder.setRole(BeanDefinition.ROLE_INFRASTRUCTURE);

        registry.registerBeanDefinition(MapperScannerConfigurer.class.getName(), builder.getBeanDefinition());
    }

    /**
     * 获取指定类型的首个 Bean 名称
     */
    private Optional<String> getBeanNameForType(Class<?> type, ListableBeanFactory factory) {
        String[] beanNames = factory.getBeanNamesForType(type);
        return beanNames.length > 0 ? Optional.of(beanNames[0]) : Optional.empty();
    }

}
