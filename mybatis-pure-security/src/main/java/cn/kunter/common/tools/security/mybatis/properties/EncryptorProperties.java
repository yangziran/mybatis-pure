package cn.kunter.common.tools.security.mybatis.properties;

import cn.kunter.common.tools.security.enums.AlgorithmType;
import cn.kunter.common.tools.security.enums.CryptoSuite;
import cn.kunter.common.tools.security.enums.EncodeType;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 持久层字段加密配置属性
 * 用于控制 MyBatis 插件在数据库读写过程中对敏感字段的加解密行为。
 * @author nature
 * @version 1.0 2026/12/5
 */
@Data
@ConfigurationProperties(prefix = "common.security.mybatis-encryptor")
public class EncryptorProperties {

    /** 是否启用字段加解密功能（默认关闭，显式开启后装配拦截器） */
    private Boolean enabled = false;

    /** 加密算法类型（如：AES, SM4, RSA, SM2）；注解未指定算法时的全局默认 */
    private AlgorithmType algorithm;

    /** 安全秘钥（对称加密算法使用） */
    private String password;

    /** 非对称加密公钥 */
    private String publicKey;

    /** 非对称加密私钥 */
    private String privateKey;

    /** 编码方式（Base64 或 Hex） */
    private EncodeType encode;

    /**
     * 实体类包路径（支持逗号/分号分隔）
     * 配置后启动时预热扫描 @EncryptField 字段缓存；未配置时运行期按需动态解析。
     */
    private String typeAliasesPackage;

    /** 密码学套件（STD 国际标准 / GM 国密标准），全局与注解均未指定算法时回退到套件配应对称算法 */
    private CryptoSuite suite = CryptoSuite.STD;

}
