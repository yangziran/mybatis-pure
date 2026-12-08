package cn.kunter.common.tools.security.mybatis.config;

import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.mybatis.interceptor.MybatisDecryptInterceptor;
import cn.kunter.common.tools.security.mybatis.interceptor.MybatisEncryptInterceptor;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import cn.kunter.common.tools.security.mybatis.pure.PureEncryptAuditFillHandler;
import org.apache.commons.lang3.StringUtils;
import org.apache.ibatis.plugin.Interceptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

/**
 * MyBatis 字段加解密自动配置
 * 负责初始化加解密管理器及 MyBatis 插件拦截器。
 * 仅当 classpath 存在 MyBatis 核心且 common.security.mybatis-encryptor.enabled=true 时装配。
 * @author nature
 * @version 1.0 2026/12/5
 */
@AutoConfiguration
@ConditionalOnClass(Interceptor.class)
@EnableConfigurationProperties(EncryptorProperties.class)
@ConditionalOnProperty(prefix = "common.security.mybatis-encryptor", name = "enabled", havingValue = "true")
public class EncryptorAutoConfiguration {

    /**
     * 初始化加解密管理器
     * 配置了实体包路径（typeAliasesPackage）时启动预热扫描字段缓存，未配置时使用纯池化模式按需解析。
     */
    @Bean
    @ConditionalOnMissingBean
    public EncryptorManager encryptorManager(EncryptorProperties properties) {
        if (StringUtils.isBlank(properties.getTypeAliasesPackage())) {
            return new EncryptorManager();
        }
        return new EncryptorManager(properties.getTypeAliasesPackage());
    }

    /**
     * 注册入参加密拦截器
     */
    @Bean
    @ConditionalOnMissingBean
    public MybatisEncryptInterceptor mybatisEncryptInterceptor(EncryptorManager encryptorManager,
                                                               EncryptorProperties properties) {
        return new MybatisEncryptInterceptor(encryptorManager, properties);
    }

    /**
     * 注册出参解密拦截器
     */
    @Bean
    @ConditionalOnMissingBean
    public MybatisDecryptInterceptor mybatisDecryptInterceptor(EncryptorManager encryptorManager,
                                                               EncryptorProperties properties) {
        return new MybatisDecryptInterceptor(encryptorManager, properties);
    }

    /**
     * 注册 Pure 按实体插入、更新加密钩子，并排在普通审计处理器之后。
     */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    @ConditionalOnMissingBean
    public PureEncryptAuditFillHandler pureEncryptAuditFillHandler(EncryptorManager encryptorManager,
                                                                   EncryptorProperties properties) {
        return new PureEncryptAuditFillHandler(encryptorManager, properties);
    }

}
