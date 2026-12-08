package cn.kunter.common.tools.security.mybatis.core;

import cn.kunter.common.tools.security.annotation.EncryptField;
import cn.kunter.common.tools.security.core.EncryptContext;
import cn.kunter.common.tools.security.core.EncryptorManager;
import cn.kunter.common.tools.security.enums.AlgorithmType;
import cn.kunter.common.tools.security.enums.EncodeType;
import cn.kunter.common.tools.security.exception.SecurityException;
import cn.kunter.common.tools.security.mybatis.properties.EncryptorProperties;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * MyBatis 实体字段共享加密组件，供参数拦截器与 Pure 审计钩子复用。
 */
@Slf4j
public class MybatisFieldEncryptor {

    private final EncryptorManager encryptorManager;
    private final EncryptorProperties defaultProperties;

    public MybatisFieldEncryptor(EncryptorManager encryptorManager, EncryptorProperties defaultProperties) {
        this.encryptorManager = encryptorManager;
        this.defaultProperties = defaultProperties;
    }

    /**
     * 递归处理原 MyBatis 支持的 POJO、Map 和 List 参数。
     * @param sourceObject 待加密对象
     */
    public void encrypt(Object sourceObject) {
        if (Objects.isNull(sourceObject)) {
            return;
        }

        if (sourceObject instanceof Map<?, ?> map) {
            map.values().forEach(this::encrypt);
            return;
        }

        if (sourceObject instanceof List<?> list) {
            list.forEach(this::encrypt);
            return;
        }

        Set<Field> fields = encryptorManager.getFieldCache(sourceObject.getClass());
        if (fields.isEmpty()) {
            return;
        }

        for (Field field : fields) {
            try {
                Object val = field.get(sourceObject);
                if (Objects.nonNull(val)) {
                    field.set(sourceObject, this.encryptField(String.valueOf(val), field));
                }
            } catch (Exception e) {
                log.error("[安全模块] MyBatis字段加密失败, className: {}, fieldName: {}",
                        sourceObject.getClass().getCanonicalName(), field.getName(), e);
                throw new SecurityException("MyBatis字段加密失败: " + field.getName(), e);
            }
        }
    }

    private String encryptField(String value, Field field) {
        if (StringUtils.isBlank(value)) {
            return value;
        }

        EncryptField encryptField = field.getAnnotation(EncryptField.class);
        EncryptContext context = new EncryptContext();

        AlgorithmType algorithm = encryptField.algorithm() == AlgorithmType.DEFAULT ? defaultProperties.getAlgorithm() :
                encryptField.algorithm();
        if (Objects.isNull(algorithm) || algorithm == AlgorithmType.DEFAULT) {
            algorithm = defaultProperties.getSuite().getSymmetricType();
        }
        context.setAlgorithm(algorithm);
        context.setEncode(encryptField.encode() == EncodeType.DEFAULT ? defaultProperties.getEncode() :
                encryptField.encode());

        context.setPassword(StringUtils.defaultIfBlank(encryptField.password(), defaultProperties.getPassword()));
        context.setPublicKey(StringUtils.defaultIfBlank(encryptField.publicKey(), defaultProperties.getPublicKey()));
        context.setPrivateKey(StringUtils.defaultIfBlank(encryptField.privateKey(), defaultProperties.getPrivateKey()));

        return encryptorManager.encrypt(value, context);
    }

}
